package ru.rezvorck.valence.sync;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;

public final class SyncScheduler {
	private static final int JOB_ID = 1001;

	private SyncScheduler() {}

	public static void schedule(Context context) {
		JobScheduler scheduler = context.getApplicationContext().getSystemService(JobScheduler.class);
		if (scheduler == null) {
			return;
		}
		JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, SyncJob.class))
				.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
				.setPeriodic(15 * 60_000L)
				.build();
		scheduler.schedule(job);
	}

	public static void cancel(Context context) {
		JobScheduler scheduler = context.getApplicationContext().getSystemService(JobScheduler.class);
		if (scheduler != null) {
			scheduler.cancel(JOB_ID);
		}
	}
}
