package com.khalabs.payeematch.sandbox;

import com.khalabs.payeematch.responder.LoggingResponderListener;
import java.io.IOException;
import java.io.PrintStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;

/**
 * Runs the sandbox on its own, for example in the Docker image. Writes the files a requester needs
 * (certificates, keys, accounts, addresses) to the output folder and runs until stopped.
 *
 * <pre>
 * java -jar payee-match-sandbox.jar [options]
 *   --port N            port to listen on (default 8443)
 *   --bind HOST         address to listen on (default 127.0.0.1)
 *   --public-host HOST  host name in reported addresses (default: the bind address)
 *   --server-name NAME  extra name for the server certificate; repeatable
 *   --transport T       mutual-tls (default), tls or http
 *   --no-signing        do not sign answers or require signed requests
 *   --accounts FILE     accounts CSV to hold instead of the standard ones
 *   --out DIR           folder for the generated files (default sandbox-out)
 * </pre>
 *
 * @author Navjyot Joshi
 */
public final class Main {

  private Main() {}

  /** Starts the sandbox. */
  public static void main(String[] args) throws IOException, InterruptedException {
    PayeeMatchSandbox.Builder b = PayeeMatchSandbox.builder().port(8443);
    Path out = Path.of("sandbox-out");
    List<String> rest = new ArrayList<>(List.of(args));
    while (!rest.isEmpty()) {
      String opt = rest.remove(0);
      switch (opt) {
        case "--port" -> b.port(Integer.parseInt(value(rest, opt)));
        case "--bind" -> b.bindHost(value(rest, opt));
        case "--public-host" -> b.publicHost(value(rest, opt));
        case "--server-name" -> b.serverName(value(rest, opt));
        case "--transport" -> b.transport(transport(value(rest, opt)));
        case "--no-signing" -> b.signing(false);
        case "--accounts" -> {
          try (Reader r =
              Files.newBufferedReader(Path.of(value(rest, opt)), StandardCharsets.UTF_8)) {
            b.accounts(SandboxAccounts.fromCsv(r));
          }
        }
        case "--out" -> out = Path.of(value(rest, opt));
        case "--help", "-h" -> {
          usage(System.out);
          return;
        }
        default -> {
          System.err.println("Unknown option: " + opt);
          usage(System.err);
          System.exit(2);
          return;
        }
      }
    }
    b.listener(new LoggingResponderListener());

    PayeeMatchSandbox sandbox = b.start();
    write(sandbox, out);
    CountDownLatch stopped = new CountDownLatch(1);
    Runtime.getRuntime()
        .addShutdownHook(
            new Thread(
                () -> {
                  sandbox.close();
                  stopped.countDown();
                },
                "payeematch-sandbox-stop"));

    PrintStream o = System.out;
    o.println(
        "Payee Match sandbox is running. Test use only: all keys and accounts are throwaway.");
    o.println("  check endpoint : " + sandbox.checkUri());
    o.println("  token endpoint : " + sandbox.tokenUri());
    o.println("  transport      : " + sandbox.transport());
    o.println("  signing        : " + (sandbox.signing() ? "on" : "off"));
    o.println("  accounts       : " + sandbox.accounts().size());
    o.println("  files          : " + out.toAbsolutePath());
    stopped.await();
  }

  /** Writes certificates, keys, accounts and addresses to {@code dir}. */
  static void write(PayeeMatchSandbox sandbox, Path dir) throws IOException {
    sandbox.pki().writeTo(dir);
    try (Writer w = Files.newBufferedWriter(dir.resolve("accounts.csv"), StandardCharsets.UTF_8)) {
      sandbox.accounts().writeCsv(w);
    }
    String props =
        "# Payee Match sandbox: addresses and identifiers for a requester. Test use only.\n"
            + "check.uri="
            + sandbox.checkUri()
            + "\ntoken.uri="
            + sandbox.tokenUri()
            + "\ntransport="
            + sandbox.transport().name().toLowerCase(Locale.ROOT).replace('_', '-')
            + "\nsigning="
            + sandbox.signing()
            + "\nsignature.header=x-jws-signature"
            + "\nclient.id="
            + SandboxPki.CLIENT_ID
            + "\nrequester.kid="
            + SandboxPki.REQUESTER_KID
            + "\nresponder.kid="
            + SandboxPki.RESPONDER_KID
            + "\n";
    Files.writeString(dir.resolve("sandbox.properties"), props, StandardCharsets.UTF_8);
  }

  private static String value(List<String> rest, String opt) {
    if (rest.isEmpty()) {
      throw new IllegalArgumentException(opt + " needs a value");
    }
    return rest.remove(0);
  }

  private static PayeeMatchSandbox.Transport transport(String text) {
    return switch (text.toLowerCase(Locale.ROOT)) {
      case "mutual-tls", "mtls" -> PayeeMatchSandbox.Transport.MUTUAL_TLS;
      case "tls" -> PayeeMatchSandbox.Transport.TLS;
      case "http", "plain-http" -> PayeeMatchSandbox.Transport.PLAIN_HTTP;
      default -> throw new IllegalArgumentException("transport must be mutual-tls, tls or http");
    };
  }

  private static void usage(PrintStream s) {
    s.println(
        "Usage: java -jar payee-match-sandbox.jar [--port N] [--bind HOST] [--public-host HOST]\n"
            + "       [--server-name NAME]... [--transport mutual-tls|tls|http] [--no-signing]\n"
            + "       [--accounts FILE] [--out DIR]");
  }
}
