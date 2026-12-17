package pl.mobilemanagement.izarzadca.tabs.profile.community;

import android.Manifest;
import android.app.DatePickerDialog;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.tabs.TabFragment;

/**
 * "Liczniki" / Meters: utility meters (water / electricity / gas), Android
 * parity of the iOS Meters screen - same kind tabs, current-reading card,
 * usage/cost chart (3/6/12 months), readings list with source filter,
 * edit/delete and the add-reading form. The phone scanner is real
 * (MeterScannerDialog: camera preview + on-device ML Kit OCR); its
 * recognised value is confirmed/edited in the same form before saving,
 * exactly like a manual entry. Readings are the existing in-memory flow
 * (same sample data as iOS); there is no meter backend endpoint yet.
 */
public class MetersFragment extends TabFragment {

    private static final int REQUEST_CAMERA = 4711;
    private static final String APARTMENT = "Apt 12 - Newtown Manor";

    private enum Kind {
        WATER(R.string.meters_water, "m³", 2, 12, "+8%", true,
                new double[]{9, 10, 11, 10, 12, 13, 11, 12, 10, 11, 11, 12}),
        ELECTRICITY(R.string.meters_electricity, "kWh", 0.85, 180, "-5%", false,
                new double[]{165, 172, 180, 158, 175, 190, 185, 178, 168, 172, 175, 180}),
        GAS(R.string.meters_gas, "m³", 1.2, 28, "+4%", true,
                new double[]{32, 30, 28, 26, 24, 22, 20, 21, 23, 25, 27, 28});

        final int labelRes;
        final String unit;
        final double unitPrice;
        final double average;
        final String trend;
        final boolean trendUp;
        final double[] monthly;

        Kind(int labelRes, String unit, double unitPrice, double average,
             String trend, boolean trendUp, double[] monthly) {
            this.labelRes = labelRes;
            this.unit = unit;
            this.unitPrice = unitPrice;
            this.average = average;
            this.trend = trend;
            this.trendUp = trendUp;
            this.monthly = monthly;
        }
    }

    private enum Source {
        SCANNER(R.string.meters_source_scanner),
        MANUAL(R.string.meters_source_manual),
        AUTOMATIC(R.string.meters_source_automatic);

        final int labelRes;

        Source(int labelRes) {
            this.labelRes = labelRes;
        }
    }

    private static final class Reading {
        String id;
        Kind kind;
        String dateIso;
        double reading;
        double usage;
        double cost;
        Source source;
        boolean approved;
        String note;
        boolean sentToManager;

        Reading(String id, Kind kind, String dateIso, double reading, double usage,
                double cost, Source source, boolean approved) {
            this.id = id;
            this.kind = kind;
            this.dateIso = dateIso;
            this.reading = reading;
            this.usage = usage;
            this.cost = cost;
            this.source = source;
            this.approved = approved;
        }
    }

    private Kind kind = Kind.WATER;
    private int period = 6;
    private boolean showsCost;
    private int selectedBar = -1;
    private Source filter; // null = all
    private final List<Reading> readings = sampleReadings();
    private int nextId = 1;
    private LinearLayout container;

    @Override
    public int getIconResource() {
        return R.drawable.ico_tab_my_orders;
    }

    @Override
    public int getTitleResource() {
        return R.string.meters_title;
    }

    @Override
    protected int getLayout() {
        return R.layout.fragment_meters;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        container = view.findViewById(R.id.meters_container);
        rebuild();
    }

    // MARK: - Screen (mirrors the iOS layout and design tokens)

    private void rebuild() {
        if (container == null) {
            return;
        }
        container.removeAllViews();

        LinearLayout kindTabs = pillRow();
        for (Kind item : Kind.values()) {
            kindTabs.addView(pill(getString(item.labelRes), item == kind, v -> {
                kind = item;
                selectedBar = -1;
                rebuild();
            }));
        }
        container.addView(kindTabs);

        container.addView(label(getString(R.string.meters_title) + " · "
                + getString(kind.labelRes), 20, true, 0x0F172A));
        container.addView(label(getString(R.string.meters_apartment) + ": " + APARTMENT,
                13, false, 0x64748B));

        List<Reading> kindReadings = kindReadings();
        container.addView(heroCard(kindReadings.isEmpty() ? null : kindReadings.get(0)));
        container.addView(chartCard());

        List<Reading> visible = new ArrayList<>();
        for (Reading reading : kindReadings) {
            if (filter == null || reading.source == filter) {
                visible.add(reading);
            }
        }
        container.addView(label(getString(R.string.meters_readings) + "  (" + visible.size() + ")",
                16, true, 0x0F172A));

        LinearLayout chips = pillRow();
        chips.addView(pill(getString(R.string.meters_filter_all), filter == null, v -> {
            filter = null;
            rebuild();
        }));
        chips.addView(pill(getString(Source.SCANNER.labelRes), filter == Source.SCANNER, v -> {
            filter = Source.SCANNER;
            rebuild();
        }));
        chips.addView(pill(getString(Source.MANUAL.labelRes), filter == Source.MANUAL, v -> {
            filter = Source.MANUAL;
            rebuild();
        }));
        container.addView(chips);

        if (visible.isEmpty()) {
            container.addView(label(getString(R.string.meters_no_readings), 13, false, 0x94A3B8));
        }
        for (Reading reading : visible) {
            container.addView(readingCard(reading));
        }

        Button scan = primaryButton(getString(R.string.meters_add_scanner));
        scan.setOnClickListener(v -> openScanner());
        container.addView(scan);
        Button manual = secondaryButton(getString(R.string.meters_enter_manually));
        manual.setOnClickListener(v -> openForm(null, ""));
        container.addView(manual);
    }

    private View heroCard(Reading current) {
        LinearLayout card = card();
        card.addView(label(getString(R.string.meters_current_reading), 11, true, 0x94A3B8));
        card.addView(label(current == null ? "—"
                        : number(current.reading) + " " + kind.unit,
                30, true, 0x2F80FF));
        card.addView(label(getString(R.string.meters_last_reading,
                current == null ? "—" : displayDate(current.dateIso)), 12, false, 0x64748B));
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setBackground(rounded(0xF8FAFC, 16));
        box.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout average = new LinearLayout(requireContext());
        average.setOrientation(LinearLayout.VERTICAL);
        average.addView(label(getString(R.string.meters_average_usage), 11, true, 0x94A3B8));
        average.addView(label(number(kind.average) + " " + kind.unit, 15, true, 0x0F172A));
        box.addView(average, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView trend = label(getString(R.string.meters_vs_last_month, kind.trend),
                11, true, kind.trendUp ? 0xB45309 : 0x059669);
        trend.setBackground(rounded(kind.trendUp ? 0xFFFBEB : 0xECFDF5, 12));
        trend.setPadding(dp(8), dp(4), dp(8), dp(4));
        box.addView(trend);
        card.addView(box);
        return card;
    }

    private View chartCard() {
        LinearLayout card = card();
        LinearLayout header = new LinearLayout(requireContext());
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.addView(label(getString(R.string.meters_usage_chart), 16, true, 0x0F172A),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView badge = label(getString(kind.labelRes), 11, true, 0x2F80FF);
        badge.setBackground(rounded(0xEFF6FF, 12));
        badge.setPadding(dp(8), dp(4), dp(8), dp(4));
        header.addView(badge);
        card.addView(header);

        LinearLayout periods = pillRow();
        for (int months : new int[]{3, 6, 12}) {
            periods.addView(pill(getString(R.string.meters_months, months), period == months, v -> {
                period = months;
                selectedBar = -1;
                rebuild();
            }));
        }
        card.addView(periods);

        LinearLayout modes = pillRow();
        modes.addView(pill(getString(R.string.meters_usage), !showsCost, v -> {
            showsCost = false;
            rebuild();
        }));
        modes.addView(pill(getString(R.string.meters_cost), showsCost, v -> {
            showsCost = true;
            rebuild();
        }));
        card.addView(modes);

        String[] months = monthNames();
        double max = 1;
        for (int i = 12 - period; i < 12; i++) {
            max = Math.max(max, showsCost ? kind.monthly[i] * kind.unitPrice : kind.monthly[i]);
        }
        LinearLayout bars = new LinearLayout(requireContext());
        bars.setOrientation(LinearLayout.HORIZONTAL);
        bars.setGravity(Gravity.BOTTOM);
        for (int i = 0; i < period; i++) {
            int index = 12 - period + i;
            double value = showsCost ? kind.monthly[index] * kind.unitPrice : kind.monthly[index];
            boolean selected = selectedBar == i;
            LinearLayout column = new LinearLayout(requireContext());
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            String valueText = showsCost ? "€" + Math.round(value) : number(value);
            TextView valueLabel = label(period == 12 ? "" : valueText, 10, true,
                    selected ? 0x2F80FF : 0x94A3B8);
            valueLabel.setGravity(Gravity.CENTER);
            column.addView(valueLabel);
            View bar = new View(requireContext());
            bar.setBackground(rounded(selected ? 0x2F80FF : 0xCC01B3EB, 6));
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Math.max(dp(8), (int) (value / max * dp(104))));
            barParams.setMargins(dp(2), dp(4), dp(2), dp(4));
            column.addView(bar, barParams);
            TextView monthLabel = label(months[index], period == 12 ? 8 : 10, true,
                    selected ? 0x2F80FF : 0x64748B);
            monthLabel.setGravity(Gravity.CENTER);
            column.addView(monthLabel);
            final int barIndex = i;
            column.setOnClickListener(v -> {
                selectedBar = selected ? -1 : barIndex;
                rebuild();
            });
            bars.addView(column, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        card.addView(bars);

        if (selectedBar >= 0 && selectedBar < period) {
            int index = 12 - period + selectedBar;
            String usage = number(kind.monthly[index]) + " " + kind.unit;
            String cost = cost(kind.monthly[index] * kind.unitPrice);
            LinearLayout detail = new LinearLayout(requireContext());
            detail.setOrientation(LinearLayout.VERTICAL);
            detail.setBackground(rounded(0xEFF6FF, 16));
            detail.setPadding(dp(12), dp(12), dp(12), dp(12));
            detail.addView(label(months[index] + " · " + (showsCost ? cost : usage),
                    13, true, 0x2F80FF));
            detail.addView(label((showsCost ? getString(R.string.meters_usage)
                            : getString(R.string.meters_cost)) + ": " + (showsCost ? usage : cost),
                    12, false, 0x334155));
            detail.addView(label(getString(R.string.meters_chart_hide_hint), 11, false, 0x94A3B8));
            card.addView(detail);
        } else {
            TextView hint = label(getString(R.string.meters_chart_hint), 11, false, 0x94A3B8);
            hint.setGravity(Gravity.CENTER);
            card.addView(hint);
        }
        return card;
    }

    private View readingCard(Reading reading) {
        LinearLayout card = card();
        LinearLayout header = new LinearLayout(requireContext());
        header.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout lines = new LinearLayout(requireContext());
        lines.setOrientation(LinearLayout.VERTICAL);
        lines.addView(label(displayDate(reading.dateIso) + " · "
                + number(reading.reading) + " " + kind.unit, 14, true, 0x0F172A));
        lines.addView(label(getString(R.string.meters_usage_in_period,
                number(reading.usage) + " " + kind.unit, cost(reading.cost)),
                12, false, 0x64748B));
        String source = getString(R.string.meters_source, getString(reading.source.labelRes));
        if (reading.note != null && !reading.note.isEmpty()) {
            source += " · " + reading.note;
        }
        lines.addView(label(source, 11, false, 0x94A3B8));
        if (reading.sentToManager) {
            lines.addView(label(getString(R.string.meters_sent_to_manager), 11, true, 0x059669));
        }
        header.addView(lines, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView badge = label(getString(reading.approved
                        ? R.string.meters_status_approved : R.string.meters_status_pending)
                .toUpperCase(Locale.ROOT), 10, true,
                reading.approved ? 0x059669 : 0xB45309);
        badge.setBackground(rounded(reading.approved ? 0xECFDF5 : 0xFFFBEB, 12));
        badge.setPadding(dp(8), dp(4), dp(8), dp(4));
        header.addView(badge);
        card.addView(header);

        LinearLayout actions = new LinearLayout(requireContext());
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button edit = secondaryButton(getString(R.string.meters_edit));
        edit.setOnClickListener(v -> openForm(reading, ""));
        actions.addView(edit, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button delete = secondaryButton(getString(R.string.meters_delete));
        delete.setTextColor(0xFFE11D48);
        delete.setOnClickListener(v -> new AlertDialog.Builder(requireContext())
                .setTitle(R.string.meters_delete_confirm)
                .setMessage(displayDate(reading.dateIso))
                .setPositiveButton(R.string.meters_delete, (dialog, which) -> {
                    readings.remove(reading);
                    rebuild();
                    toast(getString(R.string.meters_deleted));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show());
        actions.addView(delete, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(actions);
        return card;
    }

    // MARK: - Scanner (real camera + ML Kit OCR, no demo)

    private void openScanner() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
            return;
        }
        showScanner();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_CAMERA) {
            return;
        }
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            showScanner();
        } else {
            toast(getString(R.string.meters_camera_permission_denied));
            openForm(null, "");
        }
    }

    private void showScanner() {
        List<Reading> kindReadings = kindReadings();
        double previous = kindReadings.isEmpty() ? 0 : kindReadings.get(0).reading;
        MeterScannerDialog.newInstance(kind.unit, previous, kind.average,
                new MeterScannerDialog.Callback() {
                    @Override
                    public void onReadingRecognized(String reading) {
                        // Confirm/edit in the existing reading form.
                        openForm(null, reading);
                    }

                    @Override
                    public void onEnterManually() {
                        openForm(null, "");
                    }
                }).show(getChildFragmentManager(), "meter_scanner");
    }

    // MARK: - Add / edit form (same flow and validation as iOS)

    private void openForm(@Nullable Reading editing, String recognized) {
        LinearLayout form = new LinearLayout(requireContext());
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), dp(8), dp(16), dp(8));

        form.addView(label(getString(R.string.meters_meter_type), 12, true, 0x64748B));
        TextView type = label(getString(kind.labelRes) + " (" + kind.unit + ")",
                14, true, 0x2F80FF);
        type.setBackground(rounded(0xEFF6FF, 16));
        type.setPadding(dp(16), dp(12), dp(16), dp(12));
        form.addView(type);

        form.addView(label(getString(R.string.meters_meter_reading, kind.unit),
                12, true, 0x64748B));
        EditText readingField = new EditText(requireContext());
        readingField.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        readingField.setText(editing != null ? plain(editing.reading) : recognized);
        readingField.setSelection(readingField.getText().length());
        form.addView(readingField);

        form.addView(label(getString(R.string.meters_reading_date), 12, true, 0x64748B));
        final String[] dateIso = {editing != null ? editing.dateIso : todayIso()};
        Button dateButton = secondaryButton(displayDate(dateIso[0]));
        dateButton.setOnClickListener(v -> {
            Calendar calendar = parseIso(dateIso[0]);
            DatePickerDialog picker = new DatePickerDialog(requireContext(),
                    (pickerView, year, month, day) -> {
                        dateIso[0] = String.format(Locale.US, "%04d-%02d-%02d",
                                year, month + 1, day);
                        dateButton.setText(displayDate(dateIso[0]));
                    },
                    calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH),
                    calendar.get(Calendar.DAY_OF_MONTH));
            picker.getDatePicker().setMaxDate(System.currentTimeMillis());
            picker.show();
        });
        form.addView(dateButton);

        form.addView(label(getString(R.string.meters_note), 12, true, 0x64748B));
        EditText noteField = new EditText(requireContext());
        noteField.setHint(R.string.meters_note_optional);
        noteField.setText(editing != null && editing.note != null ? editing.note : "");
        form.addView(noteField);

        Switch sendSwitch = new Switch(requireContext());
        sendSwitch.setText(R.string.meters_send_to_manager);
        sendSwitch.setChecked(editing == null || editing.sentToManager);
        form.addView(sendSwitch);

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(editing == null
                        ? R.string.meters_new_reading : R.string.meters_edit_reading)
                .setView(form)
                .setPositiveButton(R.string.meters_save_reading, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.setOnShowListener(shown -> dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String error = save(editing, readingField.getText().toString(),
                            dateIso[0], noteField.getText().toString(),
                            sendSwitch.isChecked(), recognized);
                    if (error != null) {
                        toast(error);
                    } else {
                        dialog.dismiss();
                    }
                }));
        dialog.show();
    }

    /** Validates and stores the reading; returns an error message or null. */
    private String save(@Nullable Reading editing, String readingText, String dateIso,
                        String note, boolean send, String recognized) {
        double value;
        try {
            value = Double.parseDouble(readingText.replace(',', '.').trim());
        } catch (NumberFormatException e) {
            return getString(R.string.meters_invalid_reading);
        }
        if (value <= 0) {
            return getString(R.string.meters_invalid_reading);
        }
        // Usage is counted against the latest earlier reading of the same meter.
        Reading previous = null;
        for (Reading reading : kindReadings()) {
            if ((editing == null || !reading.id.equals(editing.id))
                    && reading.dateIso.compareTo(dateIso) <= 0) {
                previous = reading;
                break;
            }
        }
        if (previous != null && value < previous.reading) {
            return getString(R.string.meters_reading_too_low);
        }
        double usage = previous == null ? 0 : value - previous.reading;
        boolean scanned = !recognized.isEmpty() && recognized.equals(readingText.trim());
        Reading reading = new Reading(
                editing != null ? editing.id : "m-new-" + (nextId++),
                kind, dateIso, value, usage, usage * kind.unitPrice,
                editing != null ? editing.source
                        : (scanned ? Source.SCANNER : Source.MANUAL),
                editing != null && editing.approved);
        reading.note = note.trim().isEmpty() ? null : note.trim();
        reading.sentToManager = send;
        if (editing != null) {
            readings.set(readings.indexOf(editing), reading);
        } else {
            readings.add(reading);
        }
        rebuild();
        toast(getString(editing == null
                ? R.string.meters_saved : R.string.meters_updated));
        return null;
    }

    // MARK: - Data and formatting

    private List<Reading> kindReadings() {
        List<Reading> result = new ArrayList<>();
        for (Reading reading : readings) {
            if (reading.kind == kind) {
                result.add(reading);
            }
        }
        result.sort(Comparator.comparing((Reading r) -> r.dateIso).reversed());
        return result;
    }

    private static List<Reading> sampleReadings() {
        List<Reading> list = new ArrayList<>();
        list.add(new Reading("m-w-1", Kind.WATER, "2026-12-02", 1248, 12, 24, Source.SCANNER, true));
        list.add(new Reading("m-w-2", Kind.WATER, "2026-11-01", 1236, 11, 22, Source.MANUAL, true));
        list.add(new Reading("m-w-3", Kind.WATER, "2026-10-01", 1225, 10, 20, Source.AUTOMATIC, true));
        list.add(new Reading("m-w-4", Kind.WATER, "2026-09-01", 1215, 9, 18, Source.MANUAL, true));
        list.add(new Reading("m-e-1", Kind.ELECTRICITY, "2026-12-02", 1842, 180, 153, Source.SCANNER, true));
        list.add(new Reading("m-e-2", Kind.ELECTRICITY, "2026-11-01", 1662, 175, 148.75, Source.MANUAL, true));
        list.add(new Reading("m-e-3", Kind.ELECTRICITY, "2026-10-01", 1487, 172, 146.2, Source.AUTOMATIC, true));
        list.add(new Reading("m-e-4", Kind.ELECTRICITY, "2026-09-01", 1315, 168, 142.8, Source.MANUAL, false));
        list.add(new Reading("m-g-1", Kind.GAS, "2026-12-02", 312, 28, 33.6, Source.SCANNER, true));
        list.add(new Reading("m-g-2", Kind.GAS, "2026-11-01", 284, 27, 32.4, Source.MANUAL, true));
        list.add(new Reading("m-g-3", Kind.GAS, "2026-10-01", 257, 25, 30, Source.AUTOMATIC, true));
        list.add(new Reading("m-g-4", Kind.GAS, "2026-09-01", 232, 23, 27.6, Source.MANUAL, true));
        return list;
    }

    private String number(double value) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.getDefault());
        format.setMaximumFractionDigits(0);
        return format.format(value);
    }

    private String cost(double value) {
        NumberFormat format = NumberFormat.getNumberInstance(Locale.getDefault());
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(2);
        return "€ " + format.format(value);
    }

    private static String plain(double value) {
        if (value == Math.floor(value)) {
            return String.valueOf((long) value);
        }
        return String.valueOf(value);
    }

    private static String displayDate(String iso) {
        String[] parts = iso.split("-");
        return parts.length == 3 ? parts[2] + "." + parts[1] + "." + parts[0] : iso;
    }

    private static String todayIso() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    private static Calendar parseIso(String iso) {
        Calendar calendar = Calendar.getInstance();
        String[] parts = iso.split("-");
        if (parts.length == 3) {
            calendar.set(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]) - 1,
                    Integer.parseInt(parts[2]));
        }
        return calendar;
    }

    private String[] monthNames() {
        boolean polish = "pl".equals(Locale.getDefault().getLanguage());
        return polish
                ? new String[]{"Sty", "Lut", "Mar", "Kwi", "Maj", "Cze",
                        "Lip", "Sie", "Wrz", "Paź", "Lis", "Gru"}
                : new String[]{"Jan", "Feb", "Mar", "Apr", "May", "Jun",
                        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
    }

    // MARK: - Small view helpers

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(Color.rgb((color >> 16) & 0xFF, (color >> 8) & 0xFF, color & 0xFF));
        if ((color >> 24) != 0) {
            drawable.setAlpha((color >> 24) & 0xFF);
        }
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private TextView label(String text, int sizeSp, boolean bold, int color) {
        TextView view = new TextView(requireContext());
        view.setText(text);
        view.setTextSize(sizeSp);
        view.setTextColor(Color.rgb((color >> 16) & 0xFF, (color >> 8) & 0xFF, color & 0xFF));
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(2), 0, dp(2));
        view.setLayoutParams(params);
        return view;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(requireContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(0xF7F8FA, 16));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(8), 0, dp(8));
        card.setLayoutParams(params);
        return card;
    }

    private LinearLayout pillRow() {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(6), 0, dp(6));
        row.setLayoutParams(params);
        return row;
    }

    private Button pill(String text, boolean selected, View.OnClickListener listener) {
        Button button = new Button(requireContext());
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTextColor(selected ? Color.WHITE : 0xFF334155);
        button.setBackground(rounded(selected ? 0x2F80FF : 0xF1F5F9, 20));
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        params.setMargins(dp(2), 0, dp(2), 0);
        button.setLayoutParams(params);
        return button;
    }

    private Button primaryButton(String text) {
        Button button = new Button(requireContext());
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(Color.WHITE);
        button.setBackground(rounded(0x2F80FF, 16));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        params.setMargins(0, dp(8), 0, dp(4));
        button.setLayoutParams(params);
        return button;
    }

    private Button secondaryButton(String text) {
        Button button = new Button(requireContext());
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(0xFF0F172A);
        button.setBackground(rounded(0xF1F5F9, 16));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(2), dp(4), dp(2), dp(4));
        button.setLayoutParams(params);
        return button;
    }

    private void toast(String text) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show();
    }
}
