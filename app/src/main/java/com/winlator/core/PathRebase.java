package com.winlator.core;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

import app.gamenative.BuildConfig;

/**
 * [S24] The prebuilt runtime (Proton's ntdll.so, Xwayland, lsteamclient.so, libredirect, ...) has the upstream
 * package name compiled into its paths, so under another applicationId it looks in a directory that does not
 * exist. Both names have the same length, so the bytes are swapped in place while the files are unpacked.
 */
public abstract class PathRebase {
    private static final String TAG = "PathRebase";
    private static final byte[] FROM = "app.gamenative".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] TO = BuildConfig.APPLICATION_ID.getBytes(StandardCharsets.US_ASCII);
    private static final int MAX_TEXT_SIZE = 256 * 1024;
    private static final String STAMP = ".s24_path_rebase_1";

    public static boolean isNeeded() {
        return FROM.length == TO.length && !BuildConfig.APPLICATION_ID.equals("app.gamenative");
    }

    /** Replaces every match in data[0, length) and returns how many there were. */
    static int replace(byte[] data, int length, byte[] from, byte[] to) {
        int count = 0;
        int last = length - from.length;
        int i = 0;
        while (i <= last) {
            if (data[i] == from[0]) {
                int j = 1;
                while (j < from.length && data[i + j] == from[j]) j++;
                if (j == from.length) {
                    System.arraycopy(to, 0, data, i, to.length);
                    count++;
                    i += from.length;
                    continue;
                }
            }
            i++;
        }
        return count;
    }

    /** Copies one archive entry, swapping the package name in native libraries and small text files. */
    static boolean copy(InputStream in, OutputStream out, long size) {
        if (!isNeeded()) return StreamUtils.copy(in, out);
        try {
            int keep = FROM.length - 1;
            byte[] buffer = new byte[StreamUtils.BUFFER_SIZE + keep];
            int have = 0;
            while (have < 4) {
                int read = in.read(buffer, have, buffer.length - have);
                if (read == -1) break;
                have += read;
            }
            if (!isElf(buffer, have) && (size < 0 || size > MAX_TEXT_SIZE)) {
                out.write(buffer, 0, have);
                return StreamUtils.copy(in, out);
            }
            while (true) {
                replace(buffer, have, FROM, TO);
                // The end of the buffer may hold the start of a match, so it waits for the next read.
                int ready = Math.max(0, have - keep);
                out.write(buffer, 0, ready);
                System.arraycopy(buffer, ready, buffer, 0, have - ready);
                have -= ready;
                int read = in.read(buffer, have, buffer.length - have);
                if (read == -1) break;
                have += read;
            }
            out.write(buffer, 0, have);
            out.flush();
            return true;
        }
        catch (IOException e) {
            Log.e(TAG, "copy failed", e);
            return false;
        }
    }

    /** Fixes what an earlier version already unpacked. Runs once; call it while no guest process is running. */
    public static void fixInstalledFiles(Context context) {
        if (!isNeeded()) return;
        File filesDir = context.getFilesDir();
        File stamp = new File(filesDir, STAMP);
        if (stamp.exists()) return;
        long start = System.currentTimeMillis();
        int[] fixed = {0};
        boolean ok = true;
        for (String name : new String[]{"imagefs/usr", "imagefs/opt", "imagefs_shared", "contents", "gamescope"})
            ok &= fixTree(new File(filesDir, name), fixed);
        Log.i(TAG, "fixed " + fixed[0] + " files in " + (System.currentTimeMillis() - start) + " ms, complete=" + ok);
        if (ok) FileUtils.writeString(stamp, "1");
    }

    private static boolean fixTree(File dir, int[] fixed) {
        File[] files = dir.listFiles();
        if (files == null) return true;
        boolean ok = true;
        for (File file : files) {
            if (FileUtils.isSymlink(file)) continue;
            if (file.isDirectory()) {
                // Windows DLLs hold no Android paths; prefixes and home folders belong to the user.
                String name = file.getName();
                if (!name.endsWith("-windows") && !name.equals("home") && !name.equals(".wine")) ok &= fixTree(file, fixed);
            }
            else if (file.length() >= FROM.length) {
                try {
                    if (fixFile(file)) fixed[0]++;
                }
                catch (IOException e) {
                    Log.w(TAG, "could not fix " + file, e);
                    ok = false;
                }
            }
        }
        return ok;
    }

    private static boolean fixFile(File file) throws IOException {
        int keep = FROM.length - 1;
        byte[] buffer = new byte[StreamUtils.BUFFER_SIZE + keep];
        RandomAccessFile target = null;
        boolean readOnly = !file.canWrite();
        try (FileInputStream in = new FileInputStream(file)) {
            long offset = 0;
            int have = in.read(buffer, 0, buffer.length);
            if (have <= 0 || (!isElf(buffer, have) && file.length() > MAX_TEXT_SIZE)) return false;
            while (true) {
                if (replace(buffer, have, FROM, TO) > 0) {
                    if (target == null) {
                        if (readOnly) file.setWritable(true, true);
                        target = new RandomAccessFile(file, "rw");
                    }
                    target.seek(offset);
                    target.write(buffer, 0, have);
                }
                int ready = Math.max(0, have - keep);
                System.arraycopy(buffer, ready, buffer, 0, have - ready);
                offset += ready;
                have -= ready;
                int read = in.read(buffer, have, buffer.length - have);
                if (read == -1) break;
                have += read;
            }
            return target != null;
        }
        finally {
            if (target != null) {
                target.close();
                if (readOnly) file.setWritable(false, false);
            }
        }
    }

    private static boolean isElf(byte[] data, int length) {
        return length >= 4 && data[0] == 0x7f && data[1] == 'E' && data[2] == 'L' && data[3] == 'F';
    }
}
