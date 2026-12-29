package ru.rezvorck.valence.ui;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.Nullable;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.matrix.model.MatrixLink;

public class LinkActivity extends Activity {
	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Uri data = getIntent().getData();
		String link = data == null ? null : data.toString();
		if (link == null || MatrixLink.parse(link).kind() == MatrixLink.Kind.UNKNOWN) {
			Toast.makeText(this, R.string.link_unknown, Toast.LENGTH_LONG).show();
			Router.route(this);
		} else if (!ValenceApp.container(this).sessions().isLoggedIn()) {
			Router.login(this);
		} else {
			Router.home(this, link);
		}
		finish();
	}
}
