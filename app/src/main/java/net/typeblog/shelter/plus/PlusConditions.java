package net.typeblog.shelter.plus;

import android.content.Context;

// Tells automation apps that a Shelter state they can wait for (a mode, a focus session) changed.
// Filled in with the condition plugin.
public final class PlusConditions {
    private PlusConditions() {
    }

    public static void changed(Context context) {
        Link.stateChanged(context);
    }
}
