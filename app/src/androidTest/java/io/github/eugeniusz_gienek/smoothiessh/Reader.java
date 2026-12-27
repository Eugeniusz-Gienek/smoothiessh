package io.github.eugeniusz_gienek.smoothiessh;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

import java.io.InputStream;
import java.util.Scanner;

/** Another app that can show texts and nothing else */
public final class Reader extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setPadding(40, 200, 40, 40);
        try (InputStream in = getContentResolver().openInputStream(getIntent().getData()); Scanner all = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
            text.setText("It says: " + (all.hasNext() ? all.next().trim() : ""));
        } catch (Exception e) {
            text.setText("Failed: " + e);
        }
        setContentView(text);
    }
}
