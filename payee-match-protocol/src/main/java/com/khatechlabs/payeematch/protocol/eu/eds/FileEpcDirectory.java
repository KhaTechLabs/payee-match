package com.khatechlabs.payeematch.protocol.eu.eds;

import com.khatechlabs.payeematch.protocol.eu.Bic;
import com.khatechlabs.payeematch.protocol.eu.EpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.StaticEpcDirectory;
import com.khatechlabs.payeematch.protocol.eu.VopParticipant;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * An {@link EpcDirectory} over an EDS file on disk that is replaced when a newer file is put there.
 * The file is read at construction, and a bad file stops that with an {@link EdsFormatException},
 * so a service does not start on a directory it cannot read.
 *
 * <p>After that {@link #reloadIfChanged()} reads the file again when its time or size changed, and
 * {@link #reloadEvery} does that on a schedule. A new file that cannot be read is logged and the
 * last good directory stays in use, so a bad download does not take the service down. The log line
 * names the problem but not the content. Whoever puts the file there (a download job) should write
 * it to a temporary name and move it into place, so a half-written file is never read.
 *
 * @author Navjyot Joshi
 */
public final class FileEpcDirectory implements EpcDirectory, AutoCloseable {

  private static final System.Logger LOG = System.getLogger(FileEpcDirectory.class.getName());

  private final Path file;
  private final EdsFileLoader.Format format;
  private final Path checksumFile;
  private volatile Loaded current;
  private ScheduledExecutorService scheduler;

  /** A directory and what it was read from. */
  private record Loaded(StaticEpcDirectory directory, EdsFile content, FileTime time, long size) {}

  /**
   * Reads {@code file} in the given format. If {@code checksumFile} is not null, each read first
   * checks the file against that {@code sha256sum.txt}.
   *
   * @throws EdsFormatException if the file cannot be read or breaks a rule of the EPC schema
   */
  public FileEpcDirectory(Path file, EdsFileLoader.Format format, Path checksumFile) {
    if (file == null || format == null) {
      throw new IllegalArgumentException("file and format are required");
    }
    this.file = file;
    this.format = format;
    this.checksumFile = checksumFile;
    this.current = read();
  }

  /**
   * Reads {@code file}, whose format is taken from its extension.
   *
   * @throws EdsFormatException if the file cannot be read or breaks a rule of the EPC schema
   */
  public static FileEpcDirectory of(Path file) {
    return new FileEpcDirectory(file, EdsFileLoader.Format.of(file.getFileName().toString()), null);
  }

  /**
   * Reads the file again if its time or size changed since the last read, and uses it if it is
   * good.
   *
   * @return whether a new directory is now in use
   * @throws EdsFormatException if the changed file cannot be read or breaks a rule; the last good
   *     directory stays in use
   */
  public boolean reloadIfChanged() {
    Loaded old = current;
    try {
      if (Files.getLastModifiedTime(file).equals(old.time()) && Files.size(file) == old.size()) {
        return false;
      }
    } catch (IOException e) {
      throw new EdsFormatException("The EDS file could not be read", e);
    }
    current = read();
    return true;
  }

  /**
   * Checks the file for a change every {@code interval}, starting after one interval, on a daemon
   * thread. A failed read is logged and the last good directory stays in use. Stopped by {@link
   * #close()}.
   *
   * @throws IllegalStateException if it is already running
   */
  public synchronized FileEpcDirectory reloadEvery(Duration interval) {
    if (interval == null || interval.isZero() || interval.isNegative()) {
      throw new IllegalArgumentException("interval must be positive");
    }
    if (scheduler != null) {
      throw new IllegalStateException("Already reloading");
    }
    scheduler =
        Executors.newSingleThreadScheduledExecutor(
            r -> {
              Thread t = new Thread(r, "eds-directory-reload");
              t.setDaemon(true);
              return t;
            });
    var unused =
        scheduler.scheduleWithFixedDelay(
            () -> {
              try {
                if (reloadIfChanged()) {
                  LOG.log(
                      System.Logger.Level.INFO,
                      "EDS directory reloaded: " + current.directory().size() + " BICs");
                }
              } catch (RuntimeException e) {
                // A bad file must not stop the reload loop; the last good directory stays.
                LOG.log(
                    System.Logger.Level.WARNING,
                    "EDS file not reloaded, keeping the last good one: " + e.getMessage());
              }
            },
            interval.toMillis(),
            interval.toMillis(),
            TimeUnit.MILLISECONDS);
    return this;
  }

  /** Stops the scheduled reload, if there is one. */
  @Override
  public synchronized void close() {
    if (scheduler != null) {
      scheduler.shutdownNow();
      scheduler = null;
    }
  }

  @Override
  public Optional<VopParticipant> participant(Bic bic) {
    return current.directory().participant(bic);
  }

  @Override
  public boolean hasAuthorisation(String authorisation) {
    return current.directory().hasAuthorisation(authorisation);
  }

  /** Number of BICs the directory answers for. */
  public int size() {
    return current.directory().size();
  }

  /** The date of the file now in use, when its format carries one (not CSV). */
  public Optional<LocalDate> fileDate() {
    return current.content().fileDate();
  }

  private Loaded read() {
    try {
      FileTime time = Files.getLastModifiedTime(file);
      long size = Files.size(file);
      if (checksumFile != null) {
        EdsFileLoader.verifyChecksum(file, checksumFile);
      }
      EdsFile content = EdsFileLoader.load(file, format);
      return new Loaded(content.directory(), content, time, size);
    } catch (IOException e) {
      throw new EdsFormatException("The EDS file could not be read", e);
    }
  }
}
