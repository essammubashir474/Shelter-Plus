package net.typeblog.shelter.plus;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;

import java.util.List;

// Shake the phone to freeze the Auto Freeze list. Listens only while the watcher runs.
public final class Shake implements SensorEventListener {
    static final String PREF = "plus_shake";
    private static final float THRESHOLD = 2.6f * SensorManager.GRAVITY_EARTH;

    public static boolean enabled() {
        return Plus.store().getBoolean(PREF, false);
    }

    private final Context mContext;
    private long mFirstPeak = 0, mLastShake = 0;

    public Shake(Context context) {
        mContext = context.getApplicationContext();
    }

    public void start() {
        SensorManager sm = mContext.getSystemService(SensorManager.class);
        if (sm == null) return;
        Sensor sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (sensor != null) sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI);
    }

    public void stop() {
        SensorManager sm = mContext.getSystemService(SensorManager.class);
        if (sm != null) sm.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        float x = event.values[0], y = event.values[1], z = event.values[2];
        double g = Math.sqrt(x * x + y * y + z * z);
        if (g < THRESHOLD) return;
        long now = System.currentTimeMillis();
        // Two strong peaks within a second, at most once every five seconds
        if (now - mFirstPeak > 1000) {
            mFirstPeak = now;
            return;
        }
        if (now - mLastShake < 5000) return;
        mLastShake = now;
        mFirstPeak = 0;
        shaken(mContext);
    }

    static void shaken(Context context) {
        String[] targets = FreezeAutomation.autoPackages(context);
        List<String> frozen = Plus.setFrozen(context, Plus.setOf(targets), true);
        Stats.count(Stats.SHAKES, 1);
        DebugLog.d("Shake: froze " + frozen.size() + " app(s)");
        Undo.offer(context, frozen, java.util.Collections.emptyList());
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
