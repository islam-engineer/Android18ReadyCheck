package fixtures;

import android.content.Intent;
import android.hardware.Camera;
import android.webkit.WebView;

/** Close to the bad patterns, but fine on Android 18. */
public class Good {
    private final Object lock = new Object();
    private final Integer count = 0;

    void release(Camera c) { c.release(); }
    String word() { return "mMessages"; }
    int lock() { synchronized (lock) { return count; } }
    Intent text() { return new Intent("android.intent.action.SEND").putExtra("android.intent.extra.TEXT", "hi"); }
    Intent share(Object u) { return new Intent("android.intent.action.SEND").putExtra("android.intent.extra.STREAM", u).addFlags(1); }
    Intent capture(Object u) { return new Intent("android.media.action.IMAGE_CAPTURE").putExtra("output", u).addFlags(3); }
    void web(WebView v) { v.getSettings().setAllowContentAccess(true); v.loadUrl("content://app/page.html"); }
}
