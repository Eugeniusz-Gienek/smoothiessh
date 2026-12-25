package io.github.eugeniusz_gienek.smoothiessh;

import android.app.Activity;
import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Opens connections like JuiceSSH does for its plugins. It knows as whom to log in, but says that to nobody.
 *
 * The numbers are the places of the functions in JuiceSSH's own interface files, and it's written without those on
 * purpose: if the app had something wrong there, both would be wrong in the same way.
 */
public class PretendedSessions {
    private static final String LIBRARY = "com.sonelli.juicessh.pluginlibrary.";
    private static final Map<String, String> USERS = new HashMap<>();
    /** The key of the session, and the server */
    private static final Map<Integer, String[]> OPEN = new ConcurrentHashMap<>();
    private static volatile String announced;
    private static volatile boolean wasSlow;
    private static int count = 40;

    static {
        USERS.put("r1", "anna");
        USERS.put("r2", "filip");
        USERS.put("r3", "olek");
    }

    private static String[] session(int id, String key) {
        String[] session = OPEN.get(id);
        if (session == null || !session[0].equals(key)) throw new SecurityException("Not your session");
        return session;
    }

    public static class Connections extends Service {
        @Override
        public IBinder onBind(Intent intent) {
            return new Binder() {
                @Override
                protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws RemoteException {
                    if (code != 2 && code != 3) return super.onTransact(code, in, out, flags);
                    in.enforceInterface(LIBRARY + "IConnectionPluginService");
                    if (code == 2) {
                        announced = in.readString();
                    } else {
                        int id = in.readInt();
                        session(id, in.readString());
                        OPEN.remove(id);
                    }
                    out.writeNoException();
                    return true;
                }
            };
        }
    }

    public static class Commands extends Service {
        @Override
        public IBinder onBind(Intent intent) {
            return new Binder() {
                @Override
                protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws RemoteException {
                    if (code != 6) return super.onTransact(code, in, out, flags);
                    in.enforceInterface(LIBRARY + "IPluginService");
                    int id = in.readInt();
                    String server = session(id, in.readString())[1];
                    String command = in.readString();
                    IBinder listener = in.readStrongBinder();
                    new Thread(() -> run(server, command, listener)).start();
                    out.writeNoException();
                    return true;
                }
            };
        }

        private void run(String server, String command, IBinder listener) {
            try {
                if (server.equals("r2") && !wasSlow) {
                    wasSlow = true;
                    tell(listener, 3, 7, "Not connected yet");
                    return;
                }
                try (Socket socket = new Socket("10.0.2.2", 2223)) {
                    socket.getOutputStream().write((USERS.get(server) + "\n" + command + "\n").getBytes(StandardCharsets.UTF_8));
                    BufferedReader said = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    for (String line; (line = said.readLine()) != null; ) {
                        if (line.startsWith("1 ")) tell(listener, 2, line.substring(2)); else tell(listener, 1, Integer.parseInt(line.substring(2)));
                    }
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        private void tell(IBinder listener, int code, Object... what) throws RemoteException {
            Parcel in = Parcel.obtain();
            Parcel out = Parcel.obtain();
            in.writeInterfaceToken(LIBRARY + "listeners.ISessionExecuteListener");
            for (Object one : what) {
                if (one instanceof Integer) in.writeInt((Integer) one); else in.writeString((String) one);
            }
            listener.transact(code, in, out, 0);
            out.readException();
            in.recycle();
            out.recycle();
        }
    }

    /** Asks for a password or whatever is necessary, and leaves the number of the session behind */
    public static class Login extends Activity {
        @Override
        protected void onCreate(Bundle state) {
            super.onCreate(state);
            String server = getIntent().getData().getHost();
            boolean fine = getCallingActivity() != null && getIntent().getBooleanExtra("background", false) && server.equals(announced);
            announced = null;
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (fine && USERS.containsKey(server)) {
                    String key = UUID.randomUUID().toString();
                    OPEN.put(++count, new String[] {key, server});
                    setResult(RESULT_OK, new Intent().putExtra("session_id", count).putExtra("session_key", key));
                }
                finish();
            }, 700);
        }
    }
}
