package org.schabi.newpipe.settings;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.preference.Preference;
import androidx.preference.PreferenceManager;

import org.schabi.newpipe.App;
import org.schabi.newpipe.DownloaderImpl;
import org.schabi.newpipe.R;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.player.helper.PlayerHelper;
import org.schabi.newpipe.streams.io.NoFileManagerSafeGuard;
import org.schabi.newpipe.streams.io.StoredFileHelper;
import org.schabi.newpipe.util.Localization;
import org.schabi.newpipe.util.image.ImageStrategy;
import org.schabi.newpipe.util.image.PreferredImageQuality;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Locale;

import coil3.SingletonImageLoader;

public class ContentSettingsFragment extends BasePreferenceFragment
    implements Preference.SummaryProvider<Preference> {
    private String youtubeRestrictedModeEnabledKey;
    private final ActivityResultLauncher<Intent> requestImportCookiePathLauncher =
        registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            this::requestImportCookiePathResult
        );

    @Override
    public void onCreatePreferences(final Bundle savedInstanceState, final String rootKey) {
        youtubeRestrictedModeEnabledKey = getString(R.string.youtube_restricted_mode_enabled);

        addPreferencesFromResourceRegistry();

        setupAppLanguagePreferences();
        setupImageQualityPref();
        setupCookiePreferences();
    }

    private void setupCookiePreferences() {
        final Preference cookieEnabledPref = requirePreference(R.string.cookie_enabled);
        cookieEnabledPref.setOnPreferenceChangeListener((preference, newValue) -> {
            final boolean enabled = (boolean) newValue;
            App.setCookies(enabled);

            PreferenceManager.getDefaultSharedPreferences(requireContext())
                .edit()
                .putBoolean(getString(R.string.cookie_enabled), enabled)
                .apply();

            return true;
        });

        final Preference cookieImportPref = requirePreference(R.string.cookie_import);
        cookieImportPref.setOnPreferenceClickListener(pref -> {
            NoFileManagerSafeGuard.launchSafe(
                requestImportCookiePathLauncher,
                StoredFileHelper.getPicker(requireContext(), "text/*", null),
                TAG,
                requireContext()
            );
            return true;
        });
        cookieImportPref.setSummaryProvider(this);

        final Preference cookieClearPref = requirePreference(R.string.cookie_clear);
        cookieClearPref.setOnPreferenceClickListener(pref -> {
            App.clearCookies(App.AppFiles.getCookieFile());
            cookieImportPref.setSummaryProvider(null);
            cookieImportPref.setSummaryProvider(this);
            return true;
        });
    }

    private void requestImportCookiePathResult(final ActivityResult result) {
        if (result != null
            && result.getResultCode() == Activity.RESULT_OK
            && result.getData() != null) {
            final Uri lastImportDataUri = result.getData().getData();

            final StoredFileHelper file = new StoredFileHelper(
                requireContext(), result.getData().getData(), "text/*"
            );

            new androidx.appcompat.app.AlertDialog.Builder(requireActivity())
                .setMessage(R.string.override_current_data)
                .setPositiveButton(R.string.ok, (d, id) ->
                    importCookies(file, lastImportDataUri))
                .setNegativeButton(R.string.cancel, (d, id) ->
                    d.cancel())
                .show();
        }
    }

    private void importCookies(final StoredFileHelper file, final Uri importDataUri) {
        if (file == null || !file.existsAsFile()) {
            return;
        }

        try {
            final File tempFile = File.createTempFile(
                "cookies_",
                ".txt",
                requireContext().getCacheDir()
            );

            try (
                BufferedWriter writer =
                    new BufferedWriter(new FileWriter(tempFile));
                BufferedReader reader =
                    new BufferedReader(
                        new InputStreamReader(
                            requireContext().getContentResolver().openInputStream(importDataUri)
                        )
                    )
            ) {
                final char[] buffer = new char[4096];
                int count;

                while ((count = reader.read(buffer)) != -1) {
                    writer.write(buffer, 0, count);
                }
            }

            final int before = App.totalCookies(App.AppFiles.getCookieFile());
            if (tempFile.renameTo(App.AppFiles.getCookieFile())) {
                final int after = App.totalCookies(App.AppFiles.getCookieFile());
                App.loadCookies(App.AppFiles.getCookieFile());
                Toast.makeText(
                        requireContext(),
                        String.format("%s Cookies loaded!", after - before),
                        Toast.LENGTH_SHORT).show();
            }
        } catch (final IOException error) {
            Log.e(TAG, "Import cookie failed", error);
        }
    }

    private void setupAppLanguagePreferences() {
        final Preference appLanguagePref = requirePreference(R.string.app_language_key);
        // Android 13+ allows to set app specific languages
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appLanguagePref.setVisible(false);

            final Preference newAppLanguagePref =
                    requirePreference(R.string.app_language_android_13_and_up_key);
            newAppLanguagePref.setSummaryProvider(preference -> {
                final Locale loc = AppCompatDelegate.getApplicationLocales().get(0);
                return loc != null ? loc.getDisplayName() : getString(R.string.systems_language);
            });
            newAppLanguagePref.setOnPreferenceClickListener(preference -> {
                final Intent intent = new Intent(Settings.ACTION_APP_LOCALE_SETTINGS)
                        .setData(Uri.fromParts("package", requireContext().getPackageName(), null));
                startActivity(intent);
                return true;
            });
            newAppLanguagePref.setVisible(true);
            return;
        }

        appLanguagePref.setOnPreferenceChangeListener((preference, newValue) -> {
            final String language = (String) newValue;
            final String systemLang = getString(R.string.default_localization_key);
            final String tag = systemLang.equals(language) ? null : language;
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag));
            return true;
        });
    }

    private void setupImageQualityPref() {
        requirePreference(R.string.image_quality_key).setOnPreferenceChangeListener(
            (preference, newValue) -> {
                ImageStrategy.setPreferredImageQuality(PreferredImageQuality
                    .fromPreferenceKey(requireContext(), (String) newValue));
                final var loader = SingletonImageLoader.get(preference.getContext());
                loader.getMemoryCache().clear();
                loader.getDiskCache().clear();
                Toast.makeText(preference.getContext(),
                                R.string.thumbnail_cache_wipe_complete_notice, Toast.LENGTH_SHORT)
                        .show();
                return true;
            });
    }

    @Override
    public boolean onPreferenceTreeClick(final Preference preference) {
        if (preference.getKey().equals(youtubeRestrictedModeEnabledKey)) {
            final Context context = getContext();
            if (context != null) {
                DownloaderImpl.getInstance().updateYoutubeRestrictedModeCookies(context);
            } else {
                Log.w(TAG, "onPreferenceTreeClick: null context");
            }
        }

        return super.onPreferenceTreeClick(preference);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        final Context context = requireContext();
        NewPipe.setupLocalization(
            Localization.getPreferredLocalization(context),
            Localization.getPreferredContentCountry(context));
        PlayerHelper.resetFormat();
    }

    @Nullable
    @Override
    public CharSequence provideSummary(@NonNull final Preference preference) {
        return String.format(
            "%s%nTotal cookies: %s",
            getString(R.string.cookie_import_summary),
            App.totalCookies(App.AppFiles.getCookieFile())
        );
    }
}
