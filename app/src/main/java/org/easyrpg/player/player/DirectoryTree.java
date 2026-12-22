package org.easyrpg.player.player;

/**
 * JNI data holder expected by libeasyrpg_android.so (EasyRPG Player 0.8.1.1).
 * Do not rename class or fields — accessed via GetFieldID in filesystem_saf.cpp.
 */
public class DirectoryTree {
    public String[] names;
    public boolean[] types;

    public DirectoryTree(String[] names, boolean[] types) {
        this.names = names;
        this.types = types;
    }
}
