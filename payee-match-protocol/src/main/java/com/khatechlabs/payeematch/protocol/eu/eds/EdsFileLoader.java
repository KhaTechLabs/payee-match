package com.khatechlabs.payeematch.protocol.eu.eds;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Reads the EPC Directory Service (EDS) file for the VOP scheme (EPC057-25, files named {@code
 * EDS-VOP-V1-F-<date>.xml}, {@code .json} or {@code .csv}) into participants for the directory:
 *
 * <pre>{@code
 * EdsFile file = EdsFileLoader.load(Path.of("EDS-VOP-V1-F-2026-07-09.xml"));
 * EpcDirectory directory = file.directory();
 * }</pre>
 *
 * <p>The loader reads a file; it does not fetch one. A registered participant downloads the zip
 * from the EDS download service, checks it against {@code sha256sum.txt} (see {@link
 * #verifyChecksum}) and unpacks it. The EDS files come with their own end-user licence agreement
 * ({@code EULA_EDS.txt}), which governs the data; nothing of the EDS is part of this library.
 *
 * <p>A file that breaks a rule of the EPC schema is rejected as a whole with an {@link
 * EdsFormatException}, so a directory is never built from half a file. Reading JSON needs {@code
 * tools.jackson.core:jackson-databind} 3.x on the class path.
 *
 * @author Navjyot Joshi
 */
public final class EdsFileLoader {

  /** Largest file read, in bytes. A real EDS file is far smaller. */
  public static final long MAX_BYTES = 256L * 1024 * 1024;

  /** The format of an EDS file. */
  public enum Format {
    /** {@code .xml}. */
    XML,
    /** {@code .json}. */
    JSON,
    /** {@code .csv}. */
    CSV;

    /** The format of a file with this name, from its extension. */
    public static Format of(String fileName) {
      String n = fileName.toLowerCase(Locale.ROOT);
      if (n.endsWith(".xml")) {
        return XML;
      }
      if (n.endsWith(".json")) {
        return JSON;
      }
      if (n.endsWith(".csv")) {
        return CSV;
      }
      throw new EdsFormatException("The file name must end in .xml, .json or .csv");
    }
  }

  private EdsFileLoader() {}

  /**
   * Reads the file at {@code path}; its extension says whether it is XML, JSON or CSV.
   *
   * @throws EdsFormatException if the file breaks a rule of the EPC schema or cannot be read
   */
  public static EdsFile load(Path path) {
    return load(path, Format.of(path.getFileName().toString()));
  }

  /**
   * Reads the file at {@code path} in the given format.
   *
   * @throws EdsFormatException if the file breaks a rule of the EPC schema or cannot be read
   */
  public static EdsFile load(Path path, Format format) {
    try {
      if (Files.size(path) > MAX_BYTES) {
        throw new EdsFormatException("The file is larger than " + MAX_BYTES + " bytes");
      }
      try (InputStream in = Files.newInputStream(path)) {
        return read(in, format);
      }
    } catch (IOException e) {
      throw new EdsFormatException("The file could not be read", e);
    }
  }

  /**
   * Reads an EDS file from a stream, which is not closed. At most {@link #MAX_BYTES} are read.
   *
   * @throws EdsFormatException if the content breaks a rule of the EPC schema
   */
  public static EdsFile read(InputStream in, Format format) {
    InputStream limited = new Limited(in, MAX_BYTES);
    EdsRaw.File raw =
        switch (format) {
          case XML -> EdsXmlReader.read(limited);
          case JSON -> EdsJsonReader.read(limited);
          case CSV -> EdsCsvReader.read(limited);
        };
    return EdsMapper.map(raw);
  }

  /**
   * Checks a file against the {@code sha256sum.txt} that came with it: a line {@code <hex> <file
   * name>} (the form {@code sha256sum} writes) for the file's name.
   *
   * @throws EdsFormatException if there is no line for the file or the digest differs
   */
  public static void verifyChecksum(Path file, Path sha256sum) {
    String name = file.getFileName().toString();
    String expected = null;
    try {
      for (String line : Files.readAllLines(sha256sum, StandardCharsets.UTF_8)) {
        String l = line.strip();
        int gap = l.indexOf(' ');
        if (gap < 0) {
          continue;
        }
        String listed = l.substring(gap).strip();
        if (listed.startsWith("*")) {
          listed = listed.substring(1);
        }
        if (listed.equals(name)) {
          expected = l.substring(0, gap).toLowerCase(Locale.ROOT);
        }
      }
      if (expected == null) {
        throw new EdsFormatException("The checksum file has no line for " + name);
      }
      if (Files.size(file) > MAX_BYTES) {
        throw new EdsFormatException("The file is larger than " + MAX_BYTES + " bytes");
      }
      MessageDigest sha = MessageDigest.getInstance("SHA-256");
      try (InputStream in = Files.newInputStream(file)) {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
          sha.update(buf, 0, n);
        }
      }
      String actual = HexFormat.of().formatHex(sha.digest());
      if (!MessageDigest.isEqual(
          actual.getBytes(StandardCharsets.US_ASCII),
          expected.getBytes(StandardCharsets.US_ASCII))) {
        throw new EdsFormatException("The file does not match its checksum");
      }
    } catch (IOException e) {
      throw new EdsFormatException("The file could not be read", e);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is not available", e);
    }
  }

  /** Stops reading after a number of bytes, so an endless stream cannot fill the memory. */
  private static final class Limited extends FilterInputStream {
    private long left;

    Limited(InputStream in, long max) {
      super(in);
      this.left = max;
    }

    @Override
    public int read() throws IOException {
      if (left <= 0) {
        throw new IOException("EDS file is too large");
      }
      int b = super.read();
      if (b >= 0) {
        left--;
      }
      return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      if (left <= 0) {
        throw new IOException("EDS file is too large");
      }
      int n = super.read(b, off, (int) Math.min(len, left));
      if (n > 0) {
        left -= n;
      }
      return n;
    }
  }
}
