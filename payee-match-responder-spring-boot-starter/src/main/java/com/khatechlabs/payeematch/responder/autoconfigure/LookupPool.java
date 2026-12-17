package com.khatechlabs.payeematch.responder.autoconfigure;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.DisposableBean;

/**
 * The bounded thread pool account lookups run on. It is not exposed as an {@code ExecutorService}
 * bean so it cannot be injected into unrelated code by type.
 *
 * @author Navjyot Joshi
 */
public final class LookupPool implements DisposableBean {

  private final ThreadPoolExecutor executor;

  LookupPool(int threads, int queue) {
    if (threads < 1 || queue < 0) {
      throw new IllegalArgumentException(
          "lookup-threads must be positive, lookup-queue not negative");
    }
    AtomicInteger count = new AtomicInteger();
    ThreadFactory factory =
        r -> {
          Thread t = new Thread(r, "payeematch-lookup-" + count.incrementAndGet());
          t.setDaemon(true);
          return t;
        };
    this.executor =
        new ThreadPoolExecutor(
            threads,
            threads,
            60,
            TimeUnit.SECONDS,
            queue == 0
                ? new java.util.concurrent.SynchronousQueue<>()
                : new ArrayBlockingQueue<>(queue),
            factory,
            new ThreadPoolExecutor.AbortPolicy());
    executor.allowCoreThreadTimeOut(true);
  }

  ExecutorService executor() {
    return executor;
  }

  /** Lookups running now. */
  public int active() {
    return executor.getActiveCount();
  }

  /** Lookups waiting for a thread. */
  public int queued() {
    return executor.getQueue().size();
  }

  /** Whether a new lookup would be turned away. */
  public boolean saturated() {
    return executor.getActiveCount() >= executor.getMaximumPoolSize()
        && executor.getQueue().remainingCapacity() == 0;
  }

  @Override
  public void destroy() throws InterruptedException {
    executor.shutdown();
    if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
      executor.shutdownNow();
    }
  }
}
