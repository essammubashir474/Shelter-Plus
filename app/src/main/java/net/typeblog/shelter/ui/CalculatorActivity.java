package net.typeblog.shelter.ui;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.LocalStorageManager;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

// The disguise that works: a plain calculator. Typing the secret code and "=" opens Shelter.
// Also the decoy shown when someone fails Shelter's lock.
public class CalculatorActivity extends AppCompatActivity {
    public static final String PREF_CODE = "plus_calc_code";
    // As many digits as it takes, so also the longest code
    static final int MAX_DIGITS = 15;

    private TextView mDisplay;
    private final StringBuilder mInput = new StringBuilder();
    private BigDecimal mAcc = null;
    private char mOp = 0;
    private boolean mFresh = true;
    // The number on display was typed in, not calculated (for the duress code and the intruder
    // alert)
    private boolean mTyped = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int pad = ListStyle.dp(this, 16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad * 3, pad, pad * 2);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.colorPrimary));

        mDisplay = new TextView(this);
        mDisplay.setTextSize(48);
        mDisplay.setGravity(Gravity.END | Gravity.BOTTOM);
        mDisplay.setTextColor(ContextCompat.getColor(this, R.color.colorTextPrimary));
        mDisplay.setMaxLines(2);
        mDisplay.setText("0");
        root.addView(mDisplay, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        String[] keys = {"C", "±", "%", "÷", "7", "8", "9", "×", "4", "5", "6", "−", "1", "2", "3", "+", "0", "00", ".", "="};
        int accent = ContextCompat.getColor(this, R.color.colorAccent);
        for (String k : keys) {
            Button b = new Button(this);
            b.setText(k);
            b.setTextSize(24);
            b.setTypeface(Typeface.DEFAULT);
            boolean op = "÷×−+=".contains(k);
            if (op) b.setTextColor(accent);
            b.setOnClickListener(v -> press(k));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = ListStyle.dp(this, 72);
            grid.addView(b, lp);
        }
        root.addView(grid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        setTitle(R.string.disguise_label);
        // Back leaves the calculator open in the background, as a real calculator app does,
        // instead of closing it. Through the back dispatcher, not by overriding onBackPressed()
        // without calling super: that also works when Android's predictive back is on.
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                moveTaskToBack(true);
            }
        });
    }

    private BigDecimal current() {
        try {
            return new BigDecimal(mInput.length() == 0 ? "0" : mInput.toString());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private void show(String s) {
        mDisplay.setText(s);
    }

    private static String format(BigDecimal v) {
        BigDecimal r = v.round(new MathContext(12, RoundingMode.HALF_UP)).stripTrailingZeros();
        String s = r.toPlainString();
        return s.equals("-0") ? "0" : s;
    }

    private void press(String k) {
        switch (k) {
            case "C":
                mInput.setLength(0);
                mAcc = null;
                mOp = 0;
                mTyped = false;
                show("0");
                return;
            case "±":
                if (mInput.length() > 0 && mInput.charAt(0) == '-') mInput.deleteCharAt(0);
                else mInput.insert(0, '-');
                show(mInput.toString());
                return;
            case "%":
                mTyped = false;
                mInput.setLength(0);
                mInput.append(format(current().divide(BigDecimal.valueOf(100))));
                show(mInput.toString());
                return;
            case "=":
                // The secret door
                String code = LocalStorageManager.getInstance().getString(PREF_CODE, "");
                String typed = mInput.toString();
                if (mOp == 0 && !code.isEmpty() && code.equals(typed)) {
                    mInput.setLength(0);
                    show("0");
                    // Shelter Plus, Safety: tell the owner about wrong codes typed meanwhile
                    net.typeblog.shelter.plus.SafetyMain.onOwner(this);
                    startActivity(new Intent().setClassName(this, "net.typeblog.shelter.ui.MainScreenActivity")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    finish();
                    return;
                }
                if (mOp == 0 && !code.isEmpty()) {
                    String duress = net.typeblog.shelter.plus.SafetyMain.duressCode();
                    // Only digits typed since the last operator, "=" or "%" count, never a result
                    // the calculator worked out. compute() below clears mTyped, so pressing "="
                    // again on the same number does not count a second time.
                    if (mTyped && !duress.isEmpty() && duress.equals(typed)) {
                        // The duress code: the apps are hidden and the profile locked (or deleted)
                        // in the background, while this goes on looking like a calculator
                        net.typeblog.shelter.plus.SafetyMain.onDuress(this);
                    } else if (mTyped && typed.length() >= 3 && typed.matches("[0-9]+")) {
                        // A number typed and "=" with nothing to calculate: a guess at the code
                        net.typeblog.shelter.plus.SafetyMain.recordIntruder(this, "calc", 1);
                    }
                }
                compute();
                mOp = 0;
                return;
            case "÷":
            case "×":
            case "−":
            case "+":
                compute();
                mOp = k.charAt(0);
                mFresh = true;
                return;
            default:
                if (mFresh) {
                    mInput.setLength(0);
                    mFresh = false;
                }
                if (k.equals(".") && mInput.indexOf(".") >= 0) return;
                // (Up to 2.1.1 a longer code could be set, and then never be typed)
                if (mInput.length() < Math.max(MAX_DIGITS,
                        LocalStorageManager.getInstance().getString(PREF_CODE, "").length())) mInput.append(k);
                mTyped = true;
                show(mInput.toString());
        }
    }

    private void compute() {
        mTyped = false;
        BigDecimal value = current();
        if (mAcc == null || mOp == 0) {
            mAcc = value;
        } else {
            switch (mOp) {
                case '+':
                    mAcc = mAcc.add(value);
                    break;
                case '−':
                    mAcc = mAcc.subtract(value);
                    break;
                case '×':
                    mAcc = mAcc.multiply(value);
                    break;
                case '÷':
                    if (value.signum() == 0) {
                        show(getString(R.string.calc_error));
                        mAcc = null;
                        mInput.setLength(0);
                        return;
                    }
                    mAcc = mAcc.divide(value, 12, RoundingMode.HALF_UP);
                    break;
            }
        }
        String s = format(mAcc);
        show(s);
        mInput.setLength(0);
        mInput.append(s);
        mFresh = true;
    }
}
