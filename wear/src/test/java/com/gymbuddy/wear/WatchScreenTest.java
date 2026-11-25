package com.gymbuddy.wear;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Opens the watch screen on a round, Galaxy Watch sized display. There are no
 * Google Play services on the JVM, so it has to say so and keep its buttons off
 * instead of crashing. With GB_SHOTS=dir it also saves the screen as a PNG.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w227dp-h227dp-round-watch-xhdpi")
public class WatchScreenTest {

    @Test
    public void opensWithoutPlayServices() throws Exception {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        shadowOf(Looper.getMainLooper()).idle();
        View root = a.getWindow().getDecorView();
        List<String> t = new ArrayList<String>();
        texts(root, t);
        for (String w : new String[]{"GymBuddy", "Google Play services is missing", "Ping phone", "Set done"}) {
            assertTrue("missing \"" + w + "\" in " + t, t.contains(w));
        }
        assertFalse(find(root, "Ping phone").isEnabled());
        assertFalse(find(root, "Set done").isEnabled());
        shot(root, "watch-app");
    }

    private static void texts(View v, List<String> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof TextView) out.add(((TextView) v).getText().toString());
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) texts(g.getChildAt(i), out);
        }
    }

    private static View find(View v, String text) {
        if (v instanceof TextView && text.equals(((TextView) v).getText().toString())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = find(g.getChildAt(i), text);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static void shot(View root, String name) throws Exception {
        String dir = System.getProperty("gb.shots", "");
        if (dir.isEmpty()) return;
        Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(b));
        new File(dir).mkdirs();
        FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"));
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.close();
        assertNotNull(b);
    }
}
