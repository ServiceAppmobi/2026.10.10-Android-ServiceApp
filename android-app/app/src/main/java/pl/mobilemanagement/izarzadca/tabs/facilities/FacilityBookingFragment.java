package pl.mobilemanagement.izarzadca.tabs.facilities;

import android.app.DatePickerDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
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
        }
    }

    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong("selected_date", selectedDate.getTimeInMillis());
        out.putStringArrayList("bookings", new ArrayList<>(bookings));
        out.putBoolean("showing_bookings", showingBookings);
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
            add(content, label("Available time slots", 17, true), 8);
            for (int hour : HOURS) {
                String time = String.format(Locale.getDefault(), "%02d:00 - %02d:00", hour, hour + 1);
                String dateKey = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(selectedDate.getTime());
                boolean taken = false;
                for (String booking : bookings) {
                    if (booking.startsWith(dateKey + " · " + time + " · ")) { taken = true; break; }
                }
                add(content, action(time + (taken ? "  ·  Reserved" : "  ·  Available"), !taken,
                        () -> { if (!taken) { selectedTime = time; confirmBooking(); } }), 7);
            }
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
        new DatePickerDialog(requireContext(), (picker, year, month, day) -> {
            selectedDate.set(year, month, day);
            refresh();
        }, selectedDate.get(Calendar.YEAR), selectedDate.get(Calendar.MONTH),
                selectedDate.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void confirmBooking() {
        new android.app.AlertDialog.Builder(requireContext())
                .setTitle("Confirm reservation")
                .setMessage("Choose the reservation type below to complete this sample booking.")
                .setPositiveButton("OK", (dialog, which) -> Toast.makeText(requireContext(),
                        "Select a reservation type.", Toast.LENGTH_SHORT).show())
                .setNegativeButton("Cancel", null).show();
    }

    private void createBooking(String time, String option) {
        String date = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(selectedDate.getTime());
        bookings.add(date + " · " + time + " · " + option);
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
