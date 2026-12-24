package io.github.eugeniusz_gienek.smoothiessh;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Another app that wants to use SmoothieSSH. It does what docs/OTHER-APPS.md says and shows what comes out. On purpose, it
 * has nothing from the app itself, not even its interface files.
 */
public class Visitor extends Activity {
    private static final String APP = "io.github.eugeniusz_gienek.smoothiessh";
    private static final String DOOR = APP + ".api.v1";
    private static final String LIBRARY = "com.sonelli.juicessh.pluginlibrary.";

    private final IBinder[] services = new IBinder[2];
    private final List<ServiceConnection> bound = new ArrayList<>();
    private LinearLayout page;
    private String server;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(40, 240, 40, 40);
        setContentView(page);
        requestPermissions(new String[] {DOOR + ".permission.READ_CONNECTIONS", DOOR + ".permission.OPEN_SESSIONS"}, 1);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        // What JuiceSSH's library asks for
        List<String> servers = new ArrayList<>();
        try (Cursor row = getContentResolver().query(Uri.parse("content://" + DOOR + "/connections"),
            new String[] {"id", "rowid AS _id", "modified", "COALESCE(NULLIF(nickname,''), address) AS name", "address", "port", "nickname", "type"},
            "type = ?", new String[] {"0"}, "name COLLATE NOCASE ASC")) {
            while (row.moveToNext()) {
                String name = row.getString(row.getColumnIndexOrThrow("name"));
                servers.add(name + " " + row.getString(row.getColumnIndexOrThrow("address")) + " " + row.getInt(row.getColumnIndexOrThrow("port")));
                if (server == null || name.equals("Kitchen")) server = row.getString(row.getColumnIndexOrThrow("id"));
            }
        }
        say("Servers: " + String.join(", ", servers));
        List<String> groups = new ArrayList<>();
        try (Cursor row = getContentResolver().query(Uri.parse("content://" + DOOR + "/connectiongroups"), new String[] {"id", "name"}, null, null, "name COLLATE NOCASE ASC")) {
            while (row.moveToNext()) {
                try (Cursor in = getContentResolver().query(Uri.parse("content://" + DOOR + "/connectiongroupmemberships"),
                    new String[] {"connection_id"}, "group_id = ?", new String[] {row.getString(0)}, null)) {
                    groups.add(row.getString(1) + " " + in.getCount());
                }
            }
        }
        say("Groups: " + String.join(", ", groups));
        bind(0, ".connectionpluginservice");
        bind(1, ".pluginservice");
        Button button = new Button(this);
        button.setText("Log in");
        button.setAllCaps(false);
        button.setOnClickListener(view -> startActivityForResult(new Intent(APP + ".CONNECT", Uri.parse("ssh://" + server)).setPackage(APP), 2));
        page.addView(button);
    }

    private void bind(int which, String action) {
        ServiceConnection connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                services[which] = binder;
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                services[which] = null;
            }
        };
        bindService(new Intent(APP + action).setPackage(APP), connection, Context.BIND_AUTO_CREATE);
        bound.add(connection);
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (result != RESULT_OK) {
            say("Not let in");
            return;
        }
        int id = data.getIntExtra("session_id", -1);
        String key = data.getStringExtra("session_key");
        call(0, "IConnectionPluginService", 4, id, key, new Listener("listeners.ISessionFinishedListener", id, key));
        try {
            call(1, "IPluginService", 6, id, "not the key", "id -un", new Listener("listeners.ISessionExecuteListener", id, key));
        } catch (SecurityException e) {
            say("Somebody else's session: " + e.getMessage());
        }
        call(1, "IPluginService", 6, id, key, "id -un; echo oops >&2; printf 'zażółć 3 \\n\\nlast one'; exit 3", new Listener("listeners.ISessionExecuteListener", id, key));
    }

    private class Listener extends Binder {
        private final String type;
        private final int id;
        private final String key;

        Listener(String type, int id, String key) {
            this.type = type;
            this.id = id;
            this.key = key;
        }

        @Override
        protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws RemoteException {
            if (code > 3) return super.onTransact(code, in, out, flags);
            in.enforceInterface(LIBRARY + type);
            if (type.endsWith("ISessionFinishedListener")) {
                say("Goodbye");
            } else if (code == 2) {
                say("[" + in.readString() + "]");
            } else {
                say((code == 1 ? "Ended with " : "Problem ") + in.readInt());
                call(0, "IConnectionPluginService", 3, id, key);
            }
            out.writeNoException();
            return true;
        }
    }

    private void call(int service, String type, int code, Object... what) {
        Parcel in = Parcel.obtain();
        Parcel out = Parcel.obtain();
        try {
            in.writeInterfaceToken(LIBRARY + type);
            for (Object one : what) {
                if (one instanceof Integer) in.writeInt((Integer) one);
                else if (one instanceof IBinder) in.writeStrongBinder((IBinder) one);
                else in.writeString((String) one);
            }
            services[service].transact(code, in, out, 0);
            out.readException();
        } catch (RemoteException e) {
            say("SmoothieSSH is gone");
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    private void say(String text) {
        runOnUiThread(() -> {
            TextView line = new TextView(this);
            line.setText(text);
            page.addView(line);
        });
    }

    @Override
    protected void onDestroy() {
        bound.forEach(this::unbindService);
        super.onDestroy();
    }
}
