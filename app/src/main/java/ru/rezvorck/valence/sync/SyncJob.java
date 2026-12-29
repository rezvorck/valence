package ru.rezvorck.valence.sync;

import android.app.job.JobParameters;
import android.app.job.JobService;

import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;

public class SyncJob extends JobService {
	private SyncEngine engine;

	@Override
	public boolean onStartJob(JobParameters params) {
		AppContainer container = ValenceApp.container(this);
		if (container.sessions().get() == null) {
			return false;
		}
		SyncEngine current = container.syncEngine();
		if (current == null || current.isRunning()) {
			return false;
		}
		engine = current;
		current.runUntilCaughtUp(() -> container.executors().postToMain(() -> {
			engine = null;
			jobFinished(params, false);
		}));
		return true;
	}

	@Override
	public boolean onStopJob(JobParameters params) {
		if (engine != null) {
			engine.stop();
		}
		return true;
	}
}
