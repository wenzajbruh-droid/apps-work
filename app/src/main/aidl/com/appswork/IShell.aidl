package com.appswork;

import android.view.MotionEvent;
import android.view.Surface;

interface IShell {
    // 16777114 is the id Shizuku calls to stop the service
    void destroy() = 16777114;
    int createDisplay(in Surface surface, int width, int height, int dpi) = 1;
    void resizeDisplay(int id, int width, int height, int dpi) = 2;
    void releaseDisplay(int id) = 3;
    boolean launch(int id, String component) = 4;
    oneway void touch(int id, in MotionEvent event) = 5;
    oneway void back(int id) = 6;
    // fixed commands only, never a command string from the app
    void grantAccess(boolean notifications) = 7;
    void setHeadsUp(boolean enabled) = 8;
    oneway void hideKeyboard(int id) = 9;
}
