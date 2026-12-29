package ru.rezvorck.valence.app;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

public final class AppExecutors {
	public final Handler main = new Handler(Looper.getMainLooper());

	public final ExecutorService network = pool("network", 2);
	public final ExecutorService db = pool("db", 1);
	public final ExecutorService crypto = pool("crypto", 1);
	public final ExecutorService io = pool("io", 2);
	public final ExecutorService image = pool("image", 2);

	private static ExecutorService pool(String name, int size) {
		AtomicInteger counter = new AtomicInteger();
		ThreadFactory factory = task -> new Thread(task, name + "-" + counter.incrementAndGet());
		return Executors.newFixedThreadPool(size, factory);
	}

	public static boolean isMain() {
		return Looper.myLooper() == Looper.getMainLooper();
	}

	public void postToMain(Runnable task) {
		if (isMain()) {
			task.run();
		} else {
			main.post(task);
		}
	}
}
