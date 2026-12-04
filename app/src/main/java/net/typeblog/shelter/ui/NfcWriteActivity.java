package net.typeblog.shelter.ui;

import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;

// Writes a shelterplus:// link to an NFC tag (feature 76). Touching the tag later runs it, if
// "Let other apps control Shelter" is on.
public class NfcWriteActivity extends AppCompatActivity {
    private TextView mText;
    private String mUri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mUri = getIntent().getStringExtra("uri");
        mText = new TextView(this);
        int pad = ListStyle.dp(this, 32);
        mText.setPadding(pad, pad, pad, pad);
        mText.setGravity(Gravity.CENTER);
        mText.setTextSize(18);
        setContentView(mText);
        setTitle(R.string.nfc_title);
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(this);
        if (nfc == null) {
            mText.setText(R.string.nfc_none);
        } else if (!nfc.isEnabled()) {
            mText.setText(R.string.nfc_off);
        } else {
            mText.setText(getString(R.string.nfc_hold, getIntent().getStringExtra("label")));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(this);
        if (nfc == null || !nfc.isEnabled() || mUri == null) return;
        nfc.enableReaderMode(this, this::write, NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B
                | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V | NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS, null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(this);
        if (nfc != null) nfc.disableReaderMode(this);
    }

    private void write(Tag tag) {
        NdefMessage message = new NdefMessage(new NdefRecord[]{NdefRecord.createUri(mUri)});
        int result;
        try {
            Ndef ndef = Ndef.get(tag);
            if (ndef != null) {
                ndef.connect();
                if (!ndef.isWritable()) {
                    result = R.string.nfc_read_only;
                } else if (ndef.getMaxSize() < message.toByteArray().length) {
                    result = R.string.nfc_too_small;
                } else {
                    ndef.writeNdefMessage(message);
                    result = R.string.nfc_done;
                }
                ndef.close();
            } else {
                NdefFormatable f = NdefFormatable.get(tag);
                if (f == null) {
                    result = R.string.nfc_unsupported;
                } else {
                    f.connect();
                    f.format(message);
                    f.close();
                    result = R.string.nfc_done;
                }
            }
        } catch (Exception e) {
            DebugLog.e("NFC: could not write the tag", e);
            result = R.string.nfc_failed;
        }
        final int r = result;
        runOnUiThread(() -> mText.setText(r));
    }
}
