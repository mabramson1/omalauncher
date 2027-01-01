package dev.omalauncher.page;

import android.view.MotionEvent;
import android.view.Surface;

interface IPageHelper {
    String show(int place, in Surface surface, int width, int height, int dpi, float rate, boolean keyboardInside);

    void hide(int place, boolean loaded);

    void close(int place);

    String run(in String[] words);

    oneway void touch(int place, in MotionEvent event);

    void key(int place, int code);

    oneway void focus(int display);

    boolean typing(int place);

    boolean empty(int place);

    oneway void end();

    boolean mirror(in Surface surface, int width, int height);

    oneway void unmirror();

    String runFor(in String[] words, long ms);
}
