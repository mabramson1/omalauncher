package dev.omalauncher.page;

import android.view.MotionEvent;
import android.view.Surface;

interface IPageHelper {
    String show(in Surface surface, int width, int height, int dpi, float rate);

    void hide(boolean loaded);

    void close();

    String run(in String[] words);

    oneway void touch(in MotionEvent event);

    void key(int code);

    oneway void focus(int display);

    boolean typing();

    boolean empty();

    oneway void end();
}
