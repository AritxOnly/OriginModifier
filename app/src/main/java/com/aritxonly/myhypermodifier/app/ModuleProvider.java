package com.aritxonly.myhypermodifier;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Optional root-backed lookup for modules unavailable to the launcher's PackageManager. */
public final class ModuleProvider extends ContentProvider {
    private static final String LAUNCHER = "com.bbk.launcher2";
    private static final String DATABASE = "/data/adb/lspd/config/modules_config.db";
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");
    private Set<String> modules = Set.of();

    @Override public boolean onCreate() { return true; }

    @Override public synchronized Bundle call(String method, String arg, Bundle extras) {
        PackageManager pm = getContext().getPackageManager();
        try {
            ApplicationInfo launcher = pm.getApplicationInfo(LAUNCHER, 0);
            if (launcher.uid != Binder.getCallingUid() || (launcher.flags & ApplicationInfo.FLAG_SYSTEM) == 0
                    || !LAUNCHER.equals(getCallingPackage())) throw new SecurityException("launcher only");
        } catch (PackageManager.NameNotFoundException e) {
            throw new SecurityException(e);
        }
        Bundle result = new Bundle();
        try {
            if ("refresh".equals(method)) {
                modules = readModules();
                result.putStringArrayList("packages", new ArrayList<>(modules));
            } else if ("manager".equals(method)) {
                runRoot("am start -W --user current -a android.intent.action.MAIN"
                        + " -c org.lsposed.manager.LAUNCH_MANAGER -n com.android.shell/.BugreportWarningActivity"
                        + " 2>&1 | grep -q 'Status: ok'");
                result.putBoolean("ok", true);
            } else if ("launch".equals(method) && arg != null && modules.contains(arg)) {
                // The package has already passed PACKAGE validation and originates in the module DB.
                int user = android.os.UserHandle.getUserHandleForUid(Process.myUid()).hashCode();
                String state = "dumpsys package " + arg + " | grep -E '^ *User " + user
                        + ":.*installed=true .*hidden=true( |$)' >/dev/null";
                String launch = "cmd package resolve-activity --brief --user " + user
                        + " -a android.intent.action.MAIN -c ";
                String command = state + " || exit 1\npm unhide --user " + user + " " + arg
                        + " || exit 1\ntrap 'pm hide --user " + user + " " + arg + " >/dev/null' EXIT\n"
                        + "for cat in de.robv.android.xposed.category.MODULE_SETTINGS android.intent.category.LAUNCHER; do\n"
                        + " c=$(" + launch + "\"$cat\" -p " + arg + " | tail -1)\n"
                        + " case \"$c\" in " + arg + "/*) am start -W --user " + user
                        + " -n \"$c\" && sleep 2 && exit 0;; esac\ndone\nexit 1";
                runRoot(command);
                result.putBoolean("ok", true);
            }
        } catch (Exception e) {
            Log.w("OriginModifier", "模块列表 " + method, e);
            result.putBoolean("error", true);
        }
        return result;
    }

    private Set<String> readModules() throws Exception {
        File dir = Files.createTempDirectory(getContext().getCacheDir().toPath(), "modules").toFile();
        File db = new File(dir, "modules.db");
        try {
            // Create app-owned files before su writes to them. SQLite replays a copied WAL locally.
            File wal = new File(dir, "modules.db-wal");
            Files.createFile(db.toPath());
            Files.createFile(wal.toPath());
            runRoot("cat " + DATABASE + " > '" + db + "' || exit 1\nif [ -f " + DATABASE
                    + "-wal ]; then cat " + DATABASE + "-wal > '" + wal + "'; fi");
            Set<String> packages = new HashSet<>();
            try (SQLiteDatabase snapshot = SQLiteDatabase.openDatabase(db.getPath(), null, SQLiteDatabase.OPEN_READWRITE);
                 Cursor rows = snapshot.rawQuery("SELECT module_pkg_name FROM modules", null)) {
                while (rows.moveToNext()) {
                    String pkg = rows.getString(0);
                    if (pkg != null && PACKAGE.matcher(pkg).matches()) packages.add(pkg);
                }
            }
            return packages;
        } finally {
            SQLiteDatabase.deleteDatabase(db);
            dir.delete();
        }
    }

    private static void runRoot(String command) throws Exception {
        java.lang.Process process = new ProcessBuilder("su", "-c", command)
                .redirectOutput(new File("/dev/null")).redirectError(new File("/dev/null")).start();
        try {
            if (!process.waitFor(25, TimeUnit.SECONDS) || process.exitValue() != 0)
                throw new IOException("Root operation failed");
        } finally {
            process.destroy();
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
}
