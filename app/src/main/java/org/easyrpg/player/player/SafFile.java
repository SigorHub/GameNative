package org.easyrpg.player.player;

import android.content.Context;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;

/**
 * Direct-filesystem SafFile implementation satisfying the exact JNI contract of
 * libeasyrpg_android.so (EasyRPG Player 0.8.1.1). Y91 operates with direct file
 * access under legacy/all-files storage, so every path resolves cleanly via File.
 */
public class SafFile {
    private final File file;

    private SafFile(File file) {
        this.file = file;
    }

    public static SafFile fromPath(Context context, String path) {
        if (path == null || path.isEmpty()) return null;
        return new SafFile(new File(path));
    }

    public boolean isFile() {
        return file != null && file.isFile();
    }

    public boolean isDirectory() {
        return file != null && file.isDirectory();
    }

    public boolean exists() {
        return file != null && file.exists();
    }

    public long getFilesize() {
        return (file != null && file.isFile()) ? file.length() : -1L;
    }

    public int createInputFileDescriptor() {
        if (file == null || !file.isFile()) return -1;
        try {
            ParcelFileDescriptor pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            return pfd.detachFd();
        } catch (IOException e) {
            return -1;
        }
    }

    public int createOutputFileDescriptor(boolean append) {
        if (file == null) return -1;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            int mode = ParcelFileDescriptor.MODE_WRITE_ONLY | ParcelFileDescriptor.MODE_CREATE
                    | (append ? ParcelFileDescriptor.MODE_APPEND : ParcelFileDescriptor.MODE_TRUNCATE);
            ParcelFileDescriptor pfd = ParcelFileDescriptor.open(file, mode);
            return pfd.detachFd();
        } catch (IOException e) {
            return -1;
        }
    }

    public DirectoryTree getDirectoryContent() {
        if (file == null || !file.isDirectory()) {
            return new DirectoryTree(new String[0], new boolean[0]);
        }
        File[] children = file.listFiles();
        if (children == null) {
            return new DirectoryTree(new String[0], new boolean[0]);
        }
        String[] names = new String[children.length];
        boolean[] types = new boolean[children.length];
        for (int i = 0; i < children.length; i++) {
            names[i] = children[i].getName();
            types[i] = children[i].isDirectory();
        }
        return new DirectoryTree(names, types);
    }
}
