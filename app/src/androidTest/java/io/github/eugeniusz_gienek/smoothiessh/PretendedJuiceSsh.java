package io.github.eugeniusz_gienek.smoothiessh;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

/**
 * Answers like JuiceSSH does to its plugins, with a real database behind it, so a question it couldn't understand fails
 * here, too. In Java, because it runs on its own, without the app and its Kotlin library.
 */
public class PretendedJuiceSsh extends ContentProvider {
    private SQLiteDatabase database;

    @Override
    public boolean onCreate() {
        database = SQLiteDatabase.create(null);
        database.execSQL("CREATE TABLE connection (id TEXT, modified INTEGER, nickname TEXT, address TEXT, port INTEGER, type INTEGER)");
        database.execSQL("CREATE TABLE connectiongroup (id TEXT, modified INTEGER, name TEXT)");
        database.execSQL("CREATE TABLE connectiongroupmembership (id TEXT, modified INTEGER, group_id TEXT, connection_id TEXT)");
        String[][] servers = {
            {"c1", "Media box", "192.168.0.11", "22", "0"},
            {"c2", "", "search.example.org", "22", "0"},
            {"c3", "Router", "admin@192.168.0.1", "2222", "0"},
            {"c4", "Far away", "vpn.example.org", "443", "1"},
            {"c5", "This phone", "", "0", "2"},
            {"c6", "Old switch", "192.168.0.2", "23", "3"},
            // These are real ones, see .github/servers.sh. The last one never answers
            {"r1", "Cinema", "10.0.2.2", "2224", "0"},
            {"r2", "Aquarium", "10.0.2.2", "2224", "0"},
            {"r3", "Vault", "10.0.2.2", "2224", "0"},
            {"r4", "Attic", "10.0.2.2", "2224", "0"},
        };
        for (String[] one : servers) {
            database.execSQL("INSERT INTO connection VALUES (?, 0, ?, ?, ?, ?)", one);
        }
        database.execSQL("INSERT INTO connectiongroup VALUES ('g1', 0, 'Home'), ('g2', 0, 'Internet'), ('g3', 0, 'Rack')");
        database.execSQL("INSERT INTO connectiongroupmembership VALUES ('m1', 0, 'g1', 'c1'), ('m2', 0, 'g1', 'c3'), ('m3', 0, 'g2', 'c4'), ('m4', 0, 'gone', 'c1')");
        database.execSQL("INSERT INTO connectiongroupmembership SELECT 'm' || id, 0, 'g3', id FROM connection WHERE port = 2224");
        database.execSQL("CREATE TABLE snippet (id TEXT, modified INTEGER, name TEXT, content TEXT)");
        database.execSQL("INSERT INTO snippet VALUES ('s1', 0, 'Disk space', 'df -h'), ('s2', 0, 'Update', 'sudo apt update\nsudo apt upgrade\n')");
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String order) {
        String table = uri.getLastPathSegment();
        return database.query(table.substring(0, table.length() - 1), projection, selection, arguments, null, null, order);
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] arguments) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] arguments) {
        throw new UnsupportedOperationException();
    }
}
