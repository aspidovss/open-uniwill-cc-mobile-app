package app.uniwill.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import java.util.Locale;

final class AppLanguage {
    static final String[] NAMES = {"English", "Русский", "简体中文"};
    private static final String[] TAGS = {"en", "ru", "zh-Hans"};

    static int selected(Context context) {
        String tag = preferences(context).getString("language", TAGS[0]);
        for (int i = 0; i < TAGS.length; i++) {
            if (TAGS[i].equals(tag)) return i;
        }
        return 0;
    }

    static void select(Context context, int index) {
        preferences(context).edit().putString("language", TAGS[index]).apply();
    }

    static Context wrap(Context context) {
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.setLocale(Locale.forLanguageTag(TAGS[selected(context)]));
        return context.createConfigurationContext(configuration);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("appearance", Context.MODE_PRIVATE);
    }
}
