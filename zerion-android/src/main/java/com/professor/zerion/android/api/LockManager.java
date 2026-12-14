package com.professor.zerion.android.api;

public interface LockManager {
    String ACTION_LOCK = "com.professor.zerion.android.LOCK";
    String ACTION_TIMED_SIGN_OUT =
            "com.professor.zerion.android.TIMED_SIGN_OUT";
    String EXTRA_PID = "pid";

    boolean isLocked();
    void setLocked(boolean locked);
    void checkIfLockable();
    void onActivityStart();
    void onActivityStop();
    void onSignOutAlarm();
    void signOutNow();
    androidx.lifecycle.LiveData<Boolean> isLockable();
}