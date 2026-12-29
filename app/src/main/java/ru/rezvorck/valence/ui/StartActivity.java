package ru.rezvorck.valence.ui;

import android.app.Activity;
import android.os.Bundle;

public class StartActivity extends Activity {
	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Router.route(this);
		finish();
	}
}
