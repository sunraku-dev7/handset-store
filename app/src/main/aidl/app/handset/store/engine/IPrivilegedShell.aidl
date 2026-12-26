package app.handset.store.engine;

import android.os.ParcelFileDescriptor;

interface IPrivilegedShell {
    // 16777114 is the transaction code Shizuku uses to stop a user service.
    void destroy() = 16777114;

    /** Runs a command without a shell. The first line of the reply is the exit code. */
    String run(in String[] argv) = 1;

    /** Installs the APKs in one package session. Returns an empty string on success. */
    String install(in ParcelFileDescriptor[] apks, in long[] sizes) = 2;
}
