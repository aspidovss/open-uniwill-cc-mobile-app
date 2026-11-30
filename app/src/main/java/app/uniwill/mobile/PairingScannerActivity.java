package app.uniwill.mobile;

import android.content.Context;
import com.journeyapps.barcodescanner.CaptureActivity;

public final class PairingScannerActivity extends CaptureActivity {
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(AppLanguage.wrap(base));
    }
}
