package fixtures;

import android.content.Intent;

/** A capture intent needs the write flag too. */
public class ReadOnlyCapture {
    Intent capture(Object u) { return new Intent("android.media.action.IMAGE_CAPTURE").putExtra("output", u).addFlags(1); }
}
