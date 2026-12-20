package com.xaika.freebie;

import android.view.Surface;

interface IBack {
    void destroy() = 16777114;
    int open(in Surface surface, int width, int height, int dpi) = 1;
    void close() = 2;
    boolean start(String component) = 3;
    boolean gameShown(String pkg) = 4;
    void touch(int action, float x, float y, long downTime) = 5;
    String clip() = 6;
    String error() = 7;
}
