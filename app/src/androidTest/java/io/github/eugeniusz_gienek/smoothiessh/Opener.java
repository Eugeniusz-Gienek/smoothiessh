package io.github.eugeniusz_gienek.smoothiessh;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Another app that opens a file with Android's file picker, adds a line and saves it */
public final class Opener extends Activity {
    private TextView text;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        text = new TextView(this);
        text.setPadding(40, 200, 40, 40);
        text.setText("Nothing yet");
        setContentView(text);
        if (state == null) startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (data == null || data.getData() == null) {
            text.setText("Nothing chosen");
            return;
        }
        Uri file = data.getData();
        text.setText("Working");
        new Thread(() -> {
            String said;
            try {
                String before = read(file);
                try (OutputStream out = getContentResolver().openOutputStream(file, "wt")) {
                    out.write((before + "and one from another app\n").getBytes(StandardCharsets.UTF_8));
                }
                // The new one has to be there at once
                said = "Before: " + before.trim() + "\nNow: " + read(file).trim();
            } catch (Exception e) {
                said = "Failed: " + e;
            }
            String done = said;
            runOnUiThread(() -> text.setText(done));
        }).start();
    }

    private String read(Uri file) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(file)) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] part = new byte[4096];
            for (int n; (n = in.read(part)) > 0; ) all.write(part, 0, n);
            return all.toString("UTF-8");
        }
    }
}
