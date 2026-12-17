// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import java.text.NumberFormat;
import java.util.ArrayList;
import org.json.JSONArray;

/** Edits the device's live audio settings from the music player. */
final class AudioControlsDialog {
    private static final int STEP = 50;
    private final Activity activity;
    private final PlaybackClient client;
    private final AudioSettings settings;
    private final Appearance palette;
    private final SeekBar[] controls = new SeekBar[EqualizerFilter.bandCount()];
    private final TextView[] values = new TextView[controls.length];
    private final JSONArray factory = AudioSettings.presetNames();
    private final Spinner presets;
    private final Switch enabled;
    private final Button saveCurve, removeCurve;
    private final LinearLayout editor;
    private final EditText presetName;
    private final NumberFormat number = NumberFormat.getNumberInstance();
    private JSONArray custom;
    private boolean refreshing;

    static AlertDialog show(Activity activity, PlaybackClient client) {
        if (client == null || !client.canControl()) return null;
        return new AudioControlsDialog(activity, client).show();
    }

    private AudioControlsDialog(Activity activity, PlaybackClient client) {
        this.activity = activity;
        this.client = client;
        settings = new AudioSettings(activity);
        palette = Appearance.get(activity);
        number.setMaximumFractionDigits(2);
        presets = new Spinner(activity);
        enabled = new Switch(activity);
        saveCurve = button("Salvar curva");
        removeCurve = button("Excluir curva");
        editor = new LinearLayout(activity);
        presetName = new EditText(activity);
    }

    private AlertDialog show() {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(12), dp(20), dp(12));

        enabled.setText("Equalizador");
        enabled.setTextSize(18);
        PlaybackDesign.heading(enabled);
        enabled.setTextColor(palette.text);
        enabled.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked},{}},
                new int[]{palette.accent,palette.muted}));
        enabled.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked},{}},
                new int[]{PlaybackDesign.alpha(palette.accent,91),PlaybackDesign.alpha(palette.text,42)}));
        enabled.setMinimumHeight(dp(48));
        enabled.setChecked(settings.equalizerEnabled());
        content.addView(enabled);
        presets.setMinimumHeight(dp(48));
        presets.setContentDescription("Predefinição do equalizador");
        content.addView(presets, new LinearLayout.LayoutParams(-1, dp(48)));
        presets.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position > 0 && enabled.isChecked() && client.canControl()) {
                    if (position <= factory.length()) settings.selectPreset(position - 1);
                    else settings.loadPreset(custom.optString(position - factory.length() - 1));
                    refreshBands();
                }
                updateEnabled();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { updateEnabled(); }
        });

        for (int index = 0; index < controls.length; index++) addBand(content, index);
        LinearLayout actions = new LinearLayout(activity);
        actions.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(0, -2, 1);
        saveParams.setMarginEnd(dp(8));
        actions.addView(saveCurve, saveParams);
        actions.addView(removeCurve, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(actions);
        saveCurve.setOnClickListener(view -> {
            editor.setVisibility(editor.isShown() ? View.GONE : View.VISIBLE);
            if (editor.isShown()) presetName.requestFocus();
        });
        removeCurve.setOnClickListener(view -> {
            int customIndex = presets.getSelectedItemPosition() - factory.length() - 1;
            if (!client.canControl() || customIndex < 0) return;
            settings.removePreset(custom.optString(customIndex));
            refreshPresets();
        });
        editor.setOrientation(LinearLayout.VERTICAL);
        editor.setVisibility(View.GONE);
        presetName.setSingleLine();
        presetName.setHint("Nome da curva");
        presetName.setFilters(new InputFilter[]{new InputFilter.LengthFilter(40)});
        Button saveName = button("Salvar predefinição");
        saveName.setOnClickListener(view -> {
            if (!client.canControl()) return;
            String name = presetName.getText().toString().trim();
            if (name.isEmpty()) {
                presetName.setError("Informe um nome.");
            } else if (settings.savePreset(name)) {
                editor.setVisibility(View.GONE);
                presetName.setText("");
                refreshPresets();
            } else {
                presetName.setError("Você pode salvar até 12 curvas.");
            }
        });
        editor.addView(presetName);
        editor.addView(saveName);
        content.addView(editor);

        TextView transition = label("Transição entre músicas", 17, palette.text);
        PlaybackDesign.heading(transition);
        transition.setPadding(0, dp(16), 0, 0);
        content.addView(transition);
        TextView duration = label(fadeLabel(settings.crossfadeSeconds()), 14, palette.muted);
        content.addView(duration);
        SeekBar fade = slider("Duração da transição em segundos");
        fade.setMax(10);
        fade.setProgress(settings.crossfadeSeconds());
        content.addView(fade, new LinearLayout.LayoutParams(-1, dp(48)));
        fade.setOnSeekBarChangeListener(new SliderListener() {
            @Override void changed(int value) { duration.setText(fadeLabel(value)); }
            @Override void save(int value) {
                if (client.canControl()) settings.setCrossfadeSeconds(value);
            }
        });

        enabled.setOnCheckedChangeListener((view, value) -> {
            if (client.canControl()) settings.setEqualizerEnabled(value);
            updateEnabled();
        });
        refreshPresets();
        refreshBands();

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Áudio").setView(scroll)
                .setPositiveButton("Concluído", null).create();
        scroll.setVerticalScrollBarEnabled(false);
        PlaybackDesign.show(activity,dialog,palette);
        Window window = dialog.getWindow();
        if (window != null) window.setLayout(window.getAttributes().width,
                Math.min(dp(640), (int)(activity.getResources().getDisplayMetrics().heightPixels * .86)));
        return dialog;
    }

    private void addBand(LinearLayout content, int index) {
        int hz = EqualizerFilter.frequency(index);
        String frequency = hz < 1000 ? hz + " Hz" : number.format(hz / 1000.0) + " kHz";
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        String[] names = {"Subgrave", "Graves", "Médios", "Presença", "Agudos"};
        TextView name = label(names[index] + " · " + frequency, 14, palette.text);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = label("", 14, palette.muted);
        value.setFontFeatureSettings("tnum");
        value.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(value);
        values[index] = value;
        content.addView(row);

        SeekBar slider = slider("Ganho em " + frequency);
        slider.setMax(2 * EqualizerFilter.MAX_LEVEL / STEP);
        slider.setKeyProgressIncrement(1);
        slider.setOnSeekBarChangeListener(new SliderListener() {
            @Override void changed(int current) { showGain(index, level(current)); }
            @Override void save(int current) {
                if (!client.canControl() || refreshing) return;
                settings.setBand(index, level(current));
                presets.setSelection(0);
            }
        });
        content.addView(slider, new LinearLayout.LayoutParams(-1, dp(44)));
        controls[index] = slider;
    }

    private void refreshBands() {
        refreshing = true;
        int[] saved = settings.levels();
        for (int index = 0; index < controls.length; index++) {
            controls[index].setProgress(Math.round((saved[index] + EqualizerFilter.MAX_LEVEL) / (float)STEP));
            showGain(index, saved[index]);
        }
        refreshing = false;
    }

    private void refreshPresets() {
        custom = settings.customNames();
        ArrayList<String> names = new ArrayList<>();
        names.add("Escolher predefinição");
        for (int index = 0; index < factory.length(); index++) names.add(factory.optString(index));
        for (int index = 0; index < custom.length(); index++) names.add(custom.optString(index) + " (salva)");
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        presets.setAdapter(adapter);
        presets.setSelection(0);
        updateEnabled();
    }

    private void updateEnabled() {
        boolean on = enabled.isChecked();
        presets.setEnabled(on);
        saveCurve.setEnabled(on);
        removeCurve.setEnabled(on && presets.getSelectedItemPosition() > factory.length());
        saveCurve.setAlpha(on ? 1f : .45f);
        removeCurve.setAlpha(removeCurve.isEnabled() ? 1f : .45f);
        if (!on) editor.setVisibility(View.GONE);
        for (SeekBar control : controls) if (control != null) {
            control.setEnabled(on);
            control.setAlpha(on ? 1f : .45f);
        }
    }

    private void showGain(int index, int gain) {
        String text = (gain > 0 ? "+" : "") + number.format(gain / 100.0) + " dB";
        values[index].setText(text);
        values[index].setTextColor(gain == 0 ? palette.muted : palette.accent);
        SeekBar control = controls[index];
        if (control != null && android.os.Build.VERSION.SDK_INT >= 30) control.setStateDescription(text);
    }

    private int dp(float value) { return Math.round(value * activity.getResources().getDisplayMetrics().density); }
    private static int level(int progress) { return progress * STEP - EqualizerFilter.MAX_LEVEL; }
    private static String fadeLabel(int seconds) {
        return seconds == 0 ? "Desativada" : seconds == 1 ? "1 segundo" : seconds + " segundos";
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Appearance.interfaceTypeface(activity));
        view.setFontFeatureSettings("tnum");
        return view;
    }

    private Button button(String text) {
        Button button = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        button.setAllCaps(false);
        button.setText(text);
        button.setMinHeight(dp(48));
        button.setTextColor(palette.text);
        button.setTextSize(14);
        button.setTypeface(Appearance.interfaceTypeface(activity));
        button.setBackground(PlaybackDesign.ripple(activity, palette.raised, palette.text, 18));
        PlaybackDesign.press(button);
        return button;
    }

    private SeekBar slider(String description) {
        SeekBar seek = new SeekBar(activity);
        PlaybackDesign.slider(seek, palette.accent, palette.text);
        seek.setContentDescription(description);
        return seek;
    }

    private abstract static class SliderListener implements SeekBar.OnSeekBarChangeListener {
        private boolean dragging;
        abstract void changed(int value);
        abstract void save(int value);
        @Override public void onProgressChanged(SeekBar view, int value, boolean fromUser) {
            changed(value);
            if (fromUser && !dragging) save(value);
        }
        @Override public void onStartTrackingTouch(SeekBar view) { dragging = true; }
        @Override public void onStopTrackingTouch(SeekBar view) { dragging = false; save(view.getProgress()); }
    }
}
