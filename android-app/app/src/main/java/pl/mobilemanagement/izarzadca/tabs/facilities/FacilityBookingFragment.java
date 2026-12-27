package pl.mobilemanagement.izarzadca.tabs.facilities;

import android.app.DatePickerDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Locale;

/**
 * Shared-facility booking prototype. It deliberately keeps bookings in memory,
 * matching the Pool/Gym sample screen; no backend or payment calls are made.
 */
public final class FacilityBookingFragment extends Fragment {
    private static final String ARG_TITLE = "facility_title";
    private static final String ARG_OPTIONS = "facility_options";
    private static final int BLUE = Color.rgb(35, 91, 190);
    private static final int INK = Color.rgb(31, 41, 55);
    private static final int MUTED = Color.rgb(107, 114, 128);
    private static final int[] HOURS = {9, 10, 11, 12, 13, 14, 15, 16, 17};

    private String facilityTitle;
    private String[] options;
    private Calendar selectedDate = Calendar.getInstance();
    private final List<String> bookings = new ArrayList<>();
    private String selectedTime;
    private boolean showingBookings;
    private boolean repeatWeekly;
    private final Set<Integer> repeatDays = new LinkedHashSet<>();

    public static FacilityBookingFragment newInstance(String title, String[] options) {
        FacilityBookingFragment fragment = new FacilityBookingFragment();
        Bundle args = new Bundle();
        args.putString(ARG_TITLE, title);
        args.putStringArray(ARG_OPTIONS, options);
        fragment.setArguments(args);
        return fragment;
    }

    @Override public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        Bundle args = getArguments();
        facilityTitle = args == null ? "Facility" : args.getString(ARG_TITLE, "Facility");
        options = args == null ? new String[]{"General booking"} : args.getStringArray(ARG_OPTIONS);
        if (options == null || options.length == 0) options = new String[]{"General booking"};
        if (state != null) {
            selectedDate.setTimeInMillis(state.getLong("selected_date", selectedDate.getTimeInMillis()));
            bookings.addAll(state.getStringArrayList("bookings") == null ? new ArrayList<>() : state.getStringArrayList("bookings"));
            showingBookings = state.getBoolean("showing_bookings", false);
            repeatWeekly = state.getBoolean("repeat_weekly", false);
            selectedTime = state.getString("selected_time");
            int[] savedDays = state.getIntArray("repeat_days");
            if (savedDays != null) for (int day : savedDays) repeatDays.add(day);
        }
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong("selected_date", selectedDate.getTimeInMillis());
        out.putStringArrayList("bookings", new ArrayList<>(bookings));
        out.putBoolean("showing_bookings", showingBookings);
        out.putBoolean("repeat_weekly", repeatWeekly);
        out.putString("selected_time", selectedTime);
        int[] days = new int[repeatDays.size()];
        int index = 0;
        for (Integer day : repeatDays) days[index++] = day;
        out.putIntArray("repeat_days", days);
    }

    @Nullable @Override public View onCreateView(@NonNull android.view.LayoutInflater inflater,
                                                   @Nullable ViewGroup container,
                                                   @Nullable Bundle state) {
        return render();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView label(String value, int size, boolean bold) {
        TextView view = new TextView(requireContext());
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(INK);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button action(String text, boolean primary, Runnable callback) {
        Button button = new Button(requireContext());
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(primary ? Color.WHITE : BLUE);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(primary ? BLUE : Color.rgb(232, 240, 252)));
        button.setOnClickListener(v -> callback.run());
        return button;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(requireContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(18), dp(16), dp(18), dp(24));
        layout.setBackgroundColor(Color.WHITE);
        return layout;
    }

    private void add(LinearLayout parent, View child, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottom);
        parent.addView(child, lp);
    }

    private View render() {
        LinearLayout content = column();
        add(content, label(facilityTitle, 22, true), 4);
        add(content, label("Choose a date and available time to reserve this facility.", 14, false), 14);

        LinearLayout tabs = new LinearLayout(requireContext());
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.addView(action("Schedule", !showingBookings, () -> { showingBookings = false; refresh(); }),
                new LinearLayout.LayoutParams(0, dp(48), 1));
        tabs.addView(action("My bookings", showingBookings, () -> { showingBookings = true; refresh(); }),
                new LinearLayout.LayoutParams(0, dp(48), 1));
        add(content, tabs, 18);

        if (showingBookings) {
            add(content, label("My reservations", 18, true), 12);
            if (bookings.isEmpty()) add(content, label("You have no reservations yet.", 14, false), 8);
            for (String booking : new ArrayList<>(bookings)) {
                LinearLayout row = new LinearLayout(requireContext());
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setOrientation(LinearLayout.HORIZONTAL);
                TextView details = label(booking, 14, false);
                row.addView(details, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                row.addView(action("Cancel", false, () -> { bookings.remove(booking); refresh(); }));
                add(content, row, 10);
            }
        } else {
            add(content, action("Date: " + DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(selectedDate.getTime()),
                    false, this::chooseDate), 12);
            CheckBox weekly = new CheckBox(requireContext());
            weekly.setText("Repeat every week");
            weekly.setTextColor(INK);
            weekly.setChecked(repeatWeekly);
            weekly.setOnCheckedChangeListener((button, checked) -> { repeatWeekly = checked; refresh(); });
            add(content, weekly, 4);
            if (repeatWeekly) {
                add(content, label("Repeat on", 14, true), 4);
                LinearLayout daysRow = new LinearLayout(requireContext());
                daysRow.setOrientation(LinearLayout.HORIZONTAL);
                String[] dayLabels = {"M", "T", "W", "T", "F", "S", "S"};
                for (int day = 0; day < 7; day++) {
                    final int dayIndex = day;
                    CheckBox dayBox = new CheckBox(requireContext());
                    dayBox.setText(dayLabels[day]);
                    dayBox.setTextSize(12);
                    dayBox.setPadding(0, 0, 0, 0);
                    dayBox.setChecked(repeatDays.contains(day));
                    dayBox.setOnCheckedChangeListener((button, checked) -> {
                        if (checked) repeatDays.add(dayIndex); else repeatDays.remove(dayIndex);
                    });
                    daysRow.addView(dayBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                }
                add(content, daysRow, 8);
            }
            add(content, label("Available time slots", 17, true), 8);
            for (int hour : HOURS) {
                String time = String.format(Locale.getDefault(), "%02d:00 - %02d:00", hour, hour + 1);
                String dateKey = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(selectedDate.getTime());
                boolean taken = false;
                for (String booking : bookings) {
                    if (booking.startsWith(dateKey + " · " + time + " · ")) { taken = true; break; }
                }
                final boolean slotTaken = taken;
                add(content, action(time + (slotTaken ? "  ·  Reserved" : "  ·  Available"), !slotTaken,
                        () -> { if (!slotTaken) { selectedTime = time; refresh(); Toast.makeText(requireContext(), "Now choose a reservation type below.", Toast.LENGTH_SHORT).show(); } }), 7);
            }
            if (selectedTime != null) add(content, label("Selected time: " + selectedTime, 14, true), 8);
            add(content, label("Reservation type", 17, true), 8);
            for (String option : options) {
                add(content, action(option, false, () -> {
                    if (selectedTime == null) Toast.makeText(requireContext(), "Select an available time first.", Toast.LENGTH_SHORT).show();
                    else createBooking(selectedTime, option);
                }), 7);
            }
        }

        ScrollView scroll = new ScrollView(requireContext());
        scroll.setFillViewport(true);
        scroll.addView(content);
        return scroll;
    }

    private void chooseDate() {
        DatePickerDialog dialog = new DatePickerDialog(requireContext(), (picker, year, month, day) -> {
            selectedDate.set(year, month, day);
            selectedTime = null;
            refresh();
        }, selectedDate.get(Calendar.YEAR), selectedDate.get(Calendar.MONTH),
                selectedDate.get(Calendar.DAY_OF_MONTH));
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 0);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);
        dialog.getDatePicker().setMinDate(today.getTimeInMillis());
        dialog.show();
    }

    private void createBooking(String time, String option) {
        String date = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(selectedDate.getTime());
        String repeat = "";
        if (repeatWeekly) {
            String[] days = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
            List<String> selected = new ArrayList<>();
            for (int day : repeatDays) selected.add(days[day]);
            repeat = " · Weekly" + (selected.isEmpty() ? "" : " (" + android.text.TextUtils.join(", ", selected) + ")");
        }
        bookings.add(date + " · " + time + " · " + option + repeat);
        selectedTime = null;
        Toast.makeText(requireContext(), "Reservation added.", Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void refresh() {
        if (!isAdded() || !(getView() instanceof ScrollView)) return;
        ScrollView current = (ScrollView) getView();
        View replacement = render();
        if (replacement instanceof ScrollView) {
            ScrollView fresh = (ScrollView) replacement;
            View child = fresh.getChildAt(0);
            fresh.removeView(child);
            current.removeAllViews();
            current.addView(child);
            current.scrollTo(0, 0);
        }
    }
}
