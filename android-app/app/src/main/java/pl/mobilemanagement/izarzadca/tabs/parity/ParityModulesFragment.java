package pl.mobilemanagement.izarzadca.tabs.parity;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.tabs.TabLayout;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * Visual-only property-management module previews.
 * All content is illustrative; no actions are connected to a backend.
 */
public class ParityModulesFragment extends Fragment {
    private static final String STATE_TAB = "property_preview_selected_tab";
    private static final int NAVY = Color.rgb(19, 53, 91);
    private static final int BLUE = Color.rgb(37, 99, 180);
    private static final int PALE_BLUE = Color.rgb(232, 241, 252);
    private static final int SURFACE = Color.rgb(246, 248, 251);
    private static final int TEXT = Color.rgb(38, 51, 68);
    private static final int MUTED = Color.rgb(111, 124, 141);
    private static final int LINE = Color.rgb(229, 234, 241);
    private LinearLayout content;
    private int selectedTab;

    private String tr(String pl, String en) {
        return "pl".equals(Locale.getDefault().getLanguage()) ? pl : en;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull android.view.LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null) selectedTab = savedInstanceState.getInt(STATE_TAB, 0);
        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(SURFACE);
        root.setPadding(dp(16), dp(12), dp(16), 0);

        LinearLayout notice = panel(PALE_BLUE, 12, LINE);
        TextView dot = label("●", 10, BLUE, true);
        TextView noticeText = label(tr("PODGLĄD WIZUALNY  •  DANE PRZYKŁADOWE",
                "VISUAL PREVIEW  •  SAMPLE DATA"), 10, NAVY, true);
        notice.addView(dot, params(-2, -2));
        LinearLayout.LayoutParams nt = params(0, -2, 1);
        nt.leftMargin = dp(8);
        notice.addView(noticeText, nt);
        root.addView(notice, params(-1, -2));

        TabLayout tabs = new TabLayout(requireContext());
        tabs.setTabMode(TabLayout.MODE_SCROLLABLE);
        tabs.setSelectedTabIndicatorColor(BLUE);
        tabs.setSelectedTabIndicatorHeight(dp(3));
        tabs.setTabTextColors(MUTED, BLUE);
        tabs.setBackgroundColor(Color.TRANSPARENT);
        tabs.addTab(tabs.newTab().setText(tr("Głosowania", "Voting")));
        tabs.addTab(tabs.newTab().setText(tr("Goście", "Guests")));
        tabs.addTab(tabs.newTab().setText(tr("Paczki", "Parcels")));
        tabs.addTab(tabs.newTab().setText(tr("Rezerwacje", "Booking")));
        LinearLayout.LayoutParams tabLp = params(-1, dp(48));
        tabLp.topMargin = dp(8);
        root.addView(tabs, tabLp);

        ScrollView scroll = new ScrollView(requireContext());
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(14), 0, dp(28));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) {
                selectedTab = tab.getPosition();
                renderSelected();
                scroll.scrollTo(0, 0);
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });
        tabs.getTabAt(Math.max(0, Math.min(selectedTab, 3))).select();
        renderSelected();
        return root;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt(STATE_TAB, selectedTab);
        super.onSaveInstanceState(outState);
    }

    private void renderSelected() {
        content.removeAllViews();
        if (selectedTab == 0) renderVoting();
        else if (selectedTab == 1) renderGuests();
        else if (selectedTab == 2) renderParcels();
        else renderBooking();
    }

    private void renderVoting() {
        section(tr("Głosowania", "Voting"),
                tr("Głosowania wspólnoty i wyniki", "Community polls and results"));
        chips(new String[]{tr("Wszystkie", "All"), tr("Aktywne", "Active"), tr("Zakończone", "Finished")}, 0);
        pollCard(tr("Nazwa głosowania #1", "Voting name #1"),
                tr("Treść pytania?", "Question body?"), tr("WYNIKI", "RESULTS"),
                new String[]{tr("Tak", "Yes"), tr("Nie", "No")}, new int[]{25, 75}, 165);
        pollCard(tr("Nazwa głosowania #2", "Voting name #2"),
                tr("Możesz wybrać tylko jeden wariant", "You can choose only one variant"),
                tr("JEDNOKROTNY WYBÓR", "SINGLE CHOICE"),
                new String[]{tr("Tak", "Yes"), tr("Nie", "No")}, new int[]{60, 40}, 165);
        pollCard(tr("Nazwa głosowania #3", "Voting name #3"),
                tr("Możesz wybrać kilka wariantów", "You can choose several variants"),
                tr("WIELOKROTNY WYBÓR", "MULTIPLE CHOICE"),
                new String[]{tr("Odpowiedź #1", "Answer #1"), tr("Odpowiedź #2", "Answer #2"),
                        tr("Odpowiedź #3", "Answer #3")}, new int[]{45, 35, 20}, -1);
    }

    private void pollCard(String title, String question, String kind, String[] options, int[] values, int voters) {
        LinearLayout card = card();
        LinearLayout head = row();
        head.addView(label(title, 15, NAVY, true), params(0, -2, 1));
        head.addView(pill(kind, PALE_BLUE, BLUE), params(-2, -2));
        card.addView(head);
        addGap(card, 8);
        card.addView(label(question, 13, TEXT, true));
        if (voters >= 0) {
            addGap(card, 5);
            card.addView(label("♙  " + tr("Liczba głosujących: ", "Number of voters: ") + voters,
                    11, MUTED, false));
        }
        addGap(card, 12);
        for (int i = 0; i < options.length; i++) {
            LinearLayout line = row();
            line.addView(label(options[i], 12, TEXT, true), params(0, -2, 1));
            line.addView(label(values[i] + "%", 12, NAVY, true), params(-2, -2));
            card.addView(line);
            addGap(card, 5);
            card.addView(progress(values[i]));
            if (i < options.length - 1) addGap(card, 10);
        }
        content.addView(card, params(-1, -2));
    }

    private void renderGuests() {
        section(tr("Goście QR", "Guests QR"),
                tr("Zaproszenia dla Twoich gości", "Invitations for your guests"));
        LinearLayout heading = row();
        heading.addView(label(tr("Aktywne zaproszenia", "Active invitations"), 15, NAVY, true),
                params(0, -2, 1));
        heading.addView(pill("2", PALE_BLUE, BLUE), params(-2, -2));
        content.addView(heading);
        addGap(content, 10);
        inviteCard("Maria Silva", tr("Dzisiaj, 14:30 · Gość · 2 os. · Mieszkanie 402", "Today, 2:30 PM · Guest · 2 people · Apartment 402"),
                tr("QR AKTYWNY", "QR ACTIVE"));
        inviteCard("João Costa", tr("Jutro, 10:00 · Serwis · 1 os. · Mieszkanie 402", "Tomorrow, 10 AM · Service · 1 person · Apartment 402"),
                tr("OCZEKUJE", "PENDING"));
        LinearLayout form = card();
        form.addView(label(tr("Nowe zaproszenie", "New invitation"), 15, NAVY, true));
        addGap(form, 12);
        fieldPreview(form, tr("Imię i nazwisko gościa", "Guest full name"), "Maria Silva");
        fieldPreview(form, tr("Data i godzina wizyty", "Visit date and time"), "21.12.2026 · 14:30");
        fieldPreview(form, tr("Typ wizyty", "Visit type"), tr("Gość", "Guest"));
        fieldPreview(form, tr("Liczba osób", "Number of people"), "2");
        content.addView(form);
        addGap(content, 8);
        content.addView(label(tr("Elementy formularza pokazane poglądowo — bez generowania przepustki.",
                "Form fields shown for layout preview — no pass is generated."), 11, MUTED, false));
    }

    private void inviteCard(String name, String detail, String status) {
        LinearLayout card = card();
        LinearLayout head = row();
        head.addView(label(name, 14, NAVY, true), params(0, -2, 1));
        head.addView(pill(status, PALE_BLUE, BLUE), params(-2, -2));
        card.addView(head);
        addGap(card, 7);
        card.addView(label(detail, 12, MUTED, false));
        addGap(card, 12);
        LinearLayout actions = row();
        actions.addView(softAction("▦  " + tr("Pokaż QR", "Show QR")), params(0, dp(38), 1));
        LinearLayout.LayoutParams cancel = params(0, dp(38), 1);
        cancel.leftMargin = dp(8);
        actions.addView(softAction(tr("Anuluj", "Cancel")), cancel);
        card.addView(actions);
        content.addView(card);
        addGap(content, 10);
    }

    private void renderParcels() {
        section(tr("Moje paczki", "My parcels"),
                tr("Przesyłki przyjęte przez portiernię", "Deliveries received by the concierge"));
        LinearLayout summary = card();
        summary.addView(label(tr("Oczekujące na odbiór", "Awaiting collection"), 12, MUTED, false));
        addGap(summary, 4);
        summary.addView(label("2", 28, NAVY, true));
        content.addView(summary);
        addGap(content, 10);
        parcelCard("Amazon", "AMZ-20481", tr("Dzisiaj, 09:20 · Portiernia · Mieszkanie 402", "Today, 9:20 AM · Concierge · Apartment 402"),
                tr("CZEKA NA ODBIÓR", "AWAITING PICKUP"), true);
        parcelCard("DHL", "DHL-88210", tr("Wczoraj, 16:45 · Portiernia · Mieszkanie 402", "Yesterday, 4:45 PM · Concierge · Apartment 402"),
                tr("ODEBRANA", "COLLECTED"), false);
        parcelCard("iFood / Rappi", "FOOD-118", tr("Dzisiaj, 09:20 · Dostawa do drzwi", "Today, 9:20 AM · Delivered to door"),
                tr("DOSTARCZONA DO DRZWI", "DELIVERED TO DOOR"), false);
    }

    private void parcelCard(String sender, String tracking, String detail, String status, boolean waiting) {
        LinearLayout card = card();
        LinearLayout head = row();
        head.addView(label(sender, 14, NAVY, true), params(0, -2, 1));
        head.addView(pill(status, waiting ? PALE_BLUE : SURFACE, waiting ? BLUE : MUTED), params(-2, -2));
        card.addView(head);
        addGap(card, 6);
        card.addView(label(tr("Paczka #", "Parcel #") + tracking, 12, TEXT, true));
        addGap(card, 4);
        card.addView(label(detail, 11, MUTED, false));
        if (waiting) {
            addGap(card, 12);
            card.addView(softAction(tr("Potwierdzenie odbioru — podgląd", "Collection confirmation — preview")));
        }
        content.addView(card);
        addGap(content, 10);
    }

    private void renderBooking() {
        section(tr("Grafik basenu", "Pool schedule"),
                tr("Wybierz dzień, a potem termin", "Choose a day, then a time slot"));
        LinearLayout month = card();
        LinearLayout monthHead = row();
        monthHead.addView(label("‹", 23, BLUE, true), params(dp(28), -2));
        monthHead.addView(label(tr("Grudzień 2026", "December 2026"), 15, NAVY, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        monthHead.addView(label("›", 23, BLUE, true), params(dp(28), -2));
        month.addView(monthHead);
        addGap(month, 12);
        String[] days = {"Pn", "Wt", "Śr", "Cz", "Pt", "So", "Nd"};
        LinearLayout week = row();
        for (String day : days) week.addView(label(day, 10, MUTED, true), new LinearLayout.LayoutParams(0, dp(26), 1));
        month.addView(week);
        for (int w = 0; w < 5; w++) {
            LinearLayout weekRow = row();
            for (int d = 1; d <= 7; d++) {
                int number = w * 7 + d - 1;
                String value = number < 31 ? String.valueOf(number + 1) : "";
                TextView cell = label(value, 12, number == 20 ? Color.WHITE : TEXT, number == 20);
                cell.setGravity(Gravity.CENTER);
                if (number == 20) cell.setBackground(round(BLUE, 18, BLUE));
                weekRow.addView(cell, new LinearLayout.LayoutParams(0, dp(38), 1));
            }
            month.addView(weekRow);
        }
        addGap(month, 8);
        month.addView(label(tr("Wybrano: 21 grudnia 2026  ·  • rezerwacja", "Selected: 21 December 2026  ·  • booking"),
                10, MUTED, false));
        content.addView(month);
        addGap(content, 14);
        content.addView(label(tr("Terminy · Poniedziałek, 21 grudnia", "Slots · Monday, 21 December"), 15, NAVY, true));
        addGap(content, 8);
        slotCard("09:00 – 10:00", tr("Basen · 1 miejsce", "Pool · 1 space"), true);
        slotCard("10:00 – 11:00", tr("Basen · Brak miejsc", "Pool · Full"), false);
        slotCard("11:00 – 12:00", tr("Basen · 3 miejsca", "Pool · 3 spaces"), true);
        slotCard("16:00 – 17:00", tr("Basen · 2 miejsca", "Pool · 2 spaces"), true);
        addGap(content, 10);
        LinearLayout mine = card();
        mine.addView(label(tr("Moje rezerwacje", "My bookings"), 15, NAVY, true));
        addGap(mine, 8);
        mine.addView(label(tr("21 grudnia · 09:00 – 10:00 · Basen", "21 December · 9–10 AM · Pool"), 12, TEXT, true));
        mine.addView(pill(tr("ZAREZERWOWANO · DANE PRZYKŁADOWE", "BOOKED · SAMPLE DATA"), PALE_BLUE, BLUE));
        content.addView(mine);
    }

    private void slotCard(String time, String detail, boolean available) {
        LinearLayout card = card();
        LinearLayout line = row();
        LinearLayout left = new LinearLayout(requireContext());
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(label(time, 14, NAVY, true));
        addGap(left, 3);
        left.addView(label(detail, 11, MUTED, false));
        line.addView(left, params(0, -2, 1));
        line.addView(pill(available ? tr("REZERWUJ", "BOOK") : tr("BRAK MIEJSC", "FULL"),
                available ? PALE_BLUE : SURFACE, available ? BLUE : MUTED), params(-2, -2));
        card.addView(line);
        content.addView(card);
        addGap(content, 8);
    }

    private void section(String title, String subtitle) {
        content.addView(label(title, 21, NAVY, true));
        addGap(content, 4);
        content.addView(label(subtitle, 12, MUTED, false));
        addGap(content, 14);
    }

    private void chips(String[] values, int selected) {
        HorizontalScrollView scroll = new HorizontalScrollView(requireContext());
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout line = row();
        for (int i = 0; i < values.length; i++) {
            TextView chip = label(values[i], 11, i == selected ? Color.WHITE : MUTED, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(15), dp(9), dp(15), dp(9));
            chip.setBackground(round(i == selected ? BLUE : Color.WHITE, 20, i == selected ? BLUE : LINE));
            LinearLayout.LayoutParams lp = params(-2, -2);
            lp.rightMargin = dp(8);
            line.addView(chip, lp);
        }
        scroll.addView(line);
        LinearLayout.LayoutParams lp = params(-1, -2);
        lp.bottomMargin = dp(12);
        content.addView(scroll, lp);
    }

    private void fieldPreview(LinearLayout parent, String hint, String value) {
        TextView caption = label(hint, 10, MUTED, true);
        parent.addView(caption);
        addGap(parent, 5);
        TextView input = label(value, 13, TEXT, false);
        input.setPadding(dp(12), dp(12), dp(12), dp(12));
        input.setBackground(round(Color.WHITE, 12, LINE));
        parent.addView(input, params(-1, -2));
        addGap(parent, 10);
    }

    private LinearLayout card() {
        LinearLayout box = panel(Color.WHITE, 18, LINE);
        box.setPadding(dp(15), dp(14), dp(15), dp(14));
        return box;
    }

    private LinearLayout panel(int color, int radius, int stroke) {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(color, radius, stroke));
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        return box;
    }

    private TextView pill(String text, int background, int foreground) {
        TextView view = label(text, 9, foreground, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(9), dp(6), dp(9), dp(6));
        view.setBackground(round(background, 20, background));
        return view;
    }

    private View softAction(String text) {
        TextView view = label(text, 11, BLUE, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(10), dp(9), dp(10), dp(9));
        view.setBackground(round(PALE_BLUE, 12, PALE_BLUE));
        return view;
    }

    private View progress(int percent) {
        LinearLayout track = new LinearLayout(requireContext());
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(round(LINE, 8, LINE));
        track.setClipToOutline(true);
        View fill = new View(requireContext());
        fill.setBackground(round(BLUE, 8, BLUE));
        track.addView(fill, new LinearLayout.LayoutParams(0, dp(7), percent));
        View remainder = new View(requireContext());
        track.addView(remainder, new LinearLayout.LayoutParams(0, dp(7), 100 - percent));
        return track;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(requireContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private LinearLayout row() {
        LinearLayout line = new LinearLayout(requireContext());
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        return line;
    }

    private GradientDrawable round(int color, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (stroke != color) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private LinearLayout.LayoutParams params(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    private LinearLayout.LayoutParams params(int width, int height, float weight) {
        return new LinearLayout.LayoutParams(width, height, weight);
    }

    private void addGap(LinearLayout parent, int height) {
        View gap = new View(requireContext());
        parent.addView(gap, new LinearLayout.LayoutParams(1, dp(height)));
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
