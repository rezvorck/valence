package ru.rezvorck.valence.util;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

public final class Live<T> {
	public interface Observer<T> {
		void onChanged(T value);
	}

	private final Handler main = new Handler(Looper.getMainLooper());
	private final List<Observer<T>> observers = new ArrayList<>();
	private T value;
	private boolean hasValue;

	public T get() {
		return value;
	}

	public void observe(Observer<T> observer) {
		requireMain();
		if (!observers.contains(observer)) {
			observers.add(observer);
		}
		if (hasValue) {
			observer.onChanged(value);
		}
	}

	public void removeObserver(Observer<T> observer) {
		requireMain();
		observers.remove(observer);
	}

	public void removeObservers() {
		requireMain();
		observers.clear();
	}

	public void set(T next) {
		requireMain();
		value = next;
		hasValue = true;
		for (Observer<T> observer : new ArrayList<>(observers)) {
			observer.onChanged(next);
		}
	}

	public void post(T next) {
		if (Looper.myLooper() == Looper.getMainLooper()) {
			set(next);
		} else {
			main.post(() -> set(next));
		}
	}

	private static void requireMain() {
		if (Looper.myLooper() != Looper.getMainLooper()) {
			throw new IllegalStateException("Live must be used on the main thread");
		}
	}
}
