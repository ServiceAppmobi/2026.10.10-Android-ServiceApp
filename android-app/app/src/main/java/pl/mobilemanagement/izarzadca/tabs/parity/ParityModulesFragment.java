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
import androidx.core.content.res.ResourcesCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.tabs.TabLayout;

import pl.mobilemanagement.izarzadca.R;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * Visual-only property-management module previews.
 * All content is illustrative; no actions are connected to a backend.
 */
public class ParityModulesFragment extends Fragment {
    private static final String STATE_TAB = "property_preview_selected_tab";
    private static final int NAVY = Color.rgb(15, 23, 42);
    private static final int BLUE = Color.rgb(47, 128, 255);
    private static final int PALE_BLUE = Color.rgb(239, 246, 255);
    private static final int SURFACE = Color.rgb(247, 248, 250);
    private static final int TEXT = Color.rgb(51, 65, 85);
    private static final int MUTED = Color.rgb(100, 116, 139);
    private static final int LINE = Color.rgb(226, 232, 240);
    private LinearLayout content;
    private int selectedTab;
    private int guestRole;
    private int guestSection;
    private int bookingSection;
    private Typeface poppinsRegular;
    private Typeface poppinsBold;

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
        tabs.addTab(tabs.newTab().setText(tr("Goście QR + Paczki", "Guests QR + Parcels")));
        tabs.addTab(tabs.newTab().setText(tr("Basen", "Pool")));
        tabs.addTab(tabs.newTab().setText(tr("Siłownia", "Gym")));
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
        else if (selectedTab == 2) renderBooking(tr("Basen", "Pool"));
        else renderBooking(tr("Siłownia", "Gym"));
    }

    private void renderVoting() {
        section(tr("Głosowania", "Voting"),
                tr("Głosowania wspólnoty i wyniki", "Community polls and results"));
        chips(new String[]{tr("Wszystkie", "All"), tr("Aktywne", "Active"), tr("Zakończone", "Finished")}, 0);
        pollCard(tr("Nazwa głosowania #1", "Voting name #1"),
                tr("Treść pytania?", "Question body?"), tr("WYNIKI", "RESULTS"),
                new String[]{tr("Tak", "Yes"), tr("Nie", "No")}, new int[]{25, 75}, 165, false, false);
        pollCard(tr("Nazwa głosowania #2", "Voting name #2"),
                tr("Możesz wybrać tylko jeden wariant", "You can choose only one variant"),
                tr("JEDNOKROTNY WYBÓR", "SINGLE CHOICE"),
                new String[]{tr("Tak", "Yes"), tr("Nie", "No")}, new int[]{60, 40}, 165, true, false);
        pollCard(tr("Nazwa głosowania #3", "Voting name #3"),
                tr("Możesz wybrać kilka wariantów", "You can choose several variants"),
                tr("WIELOKROTNY WYBÓR", "MULTIPLE CHOICE"),
                new String[]{tr("Odpowiedź #1", "Answer #1"), tr("Odpowiedź #2", "Answer #2"),
                        tr("Odpowiedź #3", "Answer #3")}, new int[]{45, 35, 20}, -1, true, true);
    }

    private void pollCard(String title, String question, String kind, String[] options, int[] values,
                          int voters, boolean choice, boolean multiple) {
        LinearLayout card = card();
        LinearLayout head = row();
        head.addView(label(title, 15, NAVY, true), params(0, -2, 1));
        head.addView(pill(kind, PALE_BLUE, BLUE), params(-2, -2));
        card.addView(head);
        addGap(card, 4);
        card.addView(label(question, choice ? 12 : 13, choice ? MUTED : TEXT, !choice));
        if (!choice && voters >= 0) {
            addGap(card, 4);
            card.addView(label(tr("♙  Liczba głosujących: ", "♙  Number of voters: ") + voters, 11, MUTED, false));
        }
        addGap(card, 12);
        for (int i = 0; i < options.length; i++) {
            if (choice) {
                LinearLayout option = row();
                option.setPadding(dp(14), dp(12), dp(14), dp(12));
                option.setBackground(round(Color.WHITE, 15, LINE));
                TextView mark = label(multiple ? "□" : "○", 20, MUTED, false);
                option.addView(mark, params(dp(28), dp(24)));
                option.addView(label(options[i], 14, TEXT, true), params(0, -2, 1));
                card.addView(option);
                addGap(card, 8);
            } else {
                LinearLayout line = row();
                line.addView(label(options[i], 12, TEXT, true), params(0, -2, 1));
                line.addView(label(values[i] + "%", 12, NAVY, true), params(-2, -2));
                card.addView(line);
                addGap(card, 5);
                card.addView(progress(values[i]));
                if (i < options.length - 1) addGap(card, 10);
            }
        }
        if (choice) {
            TextView vote = label(tr("Głosuj", "Vote"), 13, Color.WHITE, true);
            vote.setGravity(Gravity.CENTER);
            vote.setBackground(round(MUTED, 12, MUTED));
            card.addView(vote, params(-1, dp(48)));
            if (!multiple) {
                addGap(card, 2);
                TextView hint = label(tr("Wybierz jedną opcję, aby odblokować głosowanie.",
                        "Select one option to enable Vote."), 11, MUTED, false);
                hint.setGravity(Gravity.CENTER);
                card.addView(hint);
            }
        }
        content.addView(card, params(-1, -2));
        addGap(content, 10);
    }

    private void renderGuests() {
        TabLayout roles = subTabs(new String[]{tr("Mieszkaniec", "Resident"), tr("Security / Portier", "Security / Concierge")}, guestRole);
        content.addView(roles, params(-1, dp(44)));
        roles.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) { guestRole = tab.getPosition(); guestSection = 0; rerenderGuests(); }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });
        String[] sections = guestRole == 0
                ? new String[]{tr("Goście", "Guests"), tr("Paczki", "Parcels"), tr("Historia", "History")}
                : new String[]{tr("Skanuj QR", "Scan QR"), tr("Goście dziś", "Guests today"), tr("Paczki", "Parcels"), tr("Historia", "History")};
        if (guestSection >= sections.length) guestSection = 0;
        TabLayout inner = subTabs(sections, guestSection);
        LinearLayout.LayoutParams innerLp = params(-1, dp(44));
        innerLp.topMargin = dp(6);
        content.addView(inner, innerLp);
        inner.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) { guestSection = tab.getPosition(); rerenderGuests(); }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });
        addGap(content, 12);
        LinearLayout host = content;
        LinearLayout body = new LinearLayout(requireContext());
        body.setOrientation(LinearLayout.VERTICAL);
        content = body;
        if (guestRole == 0 && guestSection == 0) renderResidentInvites();
        else if (guestRole == 0 && guestSection == 1) renderParcels();
        else if (guestRole == 0) renderGuestHistory();
        else if (guestSection == 0) renderGuestScan();
        else if (guestSection == 1) renderGuestToday();
        else if (guestSection == 2) renderParcels();
        else renderGuestHistory();
        content = host;
        host.addView(body, params(-1, -2));
    }

    private void rerenderGuests() {
        if (selectedTab == 1) {
            content.removeAllViews();
            renderGuests();
        }
    }

    private void renderResidentInvites() {
        section(tr("Goście QR", "Guests QR"),
                tr("Zaproszenia dla Twoich gości.", "Invitations for your guests."));
        LinearLayout card = card();
        LinearLayout heading = row();
        heading.addView(label(tr("Aktywne zaproszenia", "Active invitations"), 16, NAVY, true), params(0, -2, 1));
        heading.addView(pill("2", PALE_BLUE, BLUE), params(-2, -2));
        card.addView(heading);
        content.addView(card);
        addGap(content, 12);
        inviteCard("Maria Silva", tr("Dzisiaj · 18:00–22:00 · Gość · 1 os. · Mieszkanie 402", "Today · 6–10 PM · Guest · 1 person · Apartment 402"), tr("QR AKTYWNY", "QR ACTIVE"));
        inviteCard("João Pereira", tr("Jutro · 10:00–12:00 · Gość · 2 os. · Mieszkanie 402", "Tomorrow · 10 AM–12 PM · Guest · 2 people · Apartment 402"), tr("OCZEKUJE", "PENDING"));
        addGap(content, 10);
        LinearLayout form = card();
        form.addView(label(tr("Nowe zaproszenie", "New invitation"), 16, NAVY, true));
        addGap(form, 12);
        fieldPreview(form, tr("Imię i nazwisko gościa", "Guest full name"), "Maria Silva");
        fieldPreview(form, tr("Data i godzina wizyty", "Visit date and time"), "21.12.2026 · 18:00–22:00");
        fieldPreview(form, tr("Typ wizyty", "Visit type"), tr("Gość", "Guest"));
        fieldPreview(form, tr("Liczba osób", "Number of people"), "1");
        fieldPreview(form, tr("Mieszkanie", "Apartment"), "402");
        content.addView(form);
        content.addView(label(tr("Podgląd formularza — bez generowania przepustki QR.", "Form preview — no QR pass is generated."), 11, MUTED, false));
    }

    private void renderGuestScan() {
        section(tr("Skanuj QR", "Scan QR"), tr("Weryfikacja przepustki gościa", "Guest pass verification"));
        LinearLayout scanner = card();
        TextView qr = label("▦", 64, BLUE, true);
        qr.setGravity(Gravity.CENTER);
        scanner.addView(qr, params(-1, dp(180)));
        scanner.addView(label(tr("Obszar skanera QR", "QR scanner area"), 14, NAVY, true));
        addGap(scanner, 6);
        scanner.addView(label(tr("Podgląd interfejsu — aparat nie jest uruchamiany.", "Interface preview — camera is not started."), 11, MUTED, false));
        addGap(scanner, 12);
        scanner.addView(softAction(tr("Włącz latarkę · podgląd", "Turn flashlight on · preview")));
        content.addView(scanner);
        addGap(content, 10);
        LinearLayout manual = card();
        manual.addView(label(tr("Wpisz kod ręcznie", "Enter code manually"), 15, NAVY, true));
        addGap(manual, 8);
        fieldPreview(manual, tr("Kod gościa", "Guest code"), "SA-4821");
        manual.addView(softAction(tr("Szukaj · podgląd", "Search · preview")));
        content.addView(manual);
    }

    private void renderGuestToday() {
        section(tr("Goście dziś", "Guests today"), tr("3 gości na liście.", "3 guests on the list."));
        guestStatusCard("Maria Silva", tr("Dzisiaj · 18:00–22:00 · Gość · Mieszkanie 402", "Today · 6–10 PM · Guest · Apartment 402"),
                tr("QR AKTYWNY", "QR ACTIVE"), tr("Wpuść", "Admit"), tr("Szczegóły", "Details"));
        guestStatusCard("João Pereira", tr("Dzisiaj · 10:00–12:00 · 2 osoby · Mieszkanie 402", "Today · 10 AM–12 PM · 2 people · Apartment 402"),
                tr("W ŚRODKU", "INSIDE"), tr("Wyjście", "Mark as left"), tr("Szczegóły", "Details"));
        guestStatusCard("Anna Kowalska", tr("Dzisiaj · 14:00 · Mieszkanie 402", "Today · 2 PM · Apartment 402"),
                tr("OCZEKUJE", "PENDING"), tr("Wpuść", "Admit"), tr("Szczegóły", "Details"));
    }

    private void guestStatusCard(String name, String detail, String status, String primary, String secondary) {
        LinearLayout box = card();
        LinearLayout head = row();
        head.addView(label(name, 14, NAVY, true), params(0, -2, 1));
        head.addView(pill(status, PALE_BLUE, BLUE), params(-2, -2));
        box.addView(head);
        addGap(box, 6);
        box.addView(label(detail, 12, MUTED, false));
        addGap(box, 10);
        LinearLayout actions = row();
        actions.addView(softAction(primary + " · " + tr("podgląd", "preview")), params(0, dp(40), 1));
        LinearLayout.LayoutParams second = params(0, dp(40), 1);
        second.leftMargin = dp(8);
        actions.addView(softAction(secondary), second);
        box.addView(actions);
        content.addView(box);
        addGap(content, 10);
    }

    private void renderGuestHistory() {
        section(tr("Historia", "History"), tr("Wejścia, wyjścia i paczki.", "Entries, exits and parcels."));
        historyCard(tr("Paczka Mercado Libre przyjęta", "Mercado Libre parcel received"),
                tr("Paczka #ML-8841 · Mieszkanie 402 · Portiernia", "Parcel #ML-8841 · Apartment 402 · Concierge"),
                tr("Dziś, 12:40", "Today, 12:40"), tr("OCZEKUJE", "PENDING"));
        historyCard(tr("Paczka Amazon odebrana", "Amazon parcel collected"),
                tr("Paczka #AMZ-2290 · Mieszkanie 402", "Parcel #AMZ-2290 · Apartment 402"),
                tr("Dziś, 11:05", "Today, 11:05"), tr("ODEBRANA", "COLLECTED"));
        historyCard(tr("Zaproszenie utworzone", "Invitation created"),
                "Maria Silva · 21.12.2026 · 18:00–22:00",
                tr("Dziś, 09:00", "Today, 09:00"), tr("QR AKTYWNY", "QR ACTIVE"));
    }

    private void historyCard(String title, String detail, String time, String status) {
        LinearLayout box = card();
        LinearLayout head = row();
        head.addView(label(title, 14, NAVY, true), params(0, -2, 1));
        head.addView(pill(status, PALE_BLUE, BLUE), params(-2, -2));
        box.addView(head);
        addGap(box, 6);
        box.addView(label(detail, 12, TEXT, false));
        addGap(box, 4);
        box.addView(label(time, 11, MUTED, false));
        content.addView(box);
        addGap(content, 10);
    }

    private TabLayout subTabs(String[] titles, int selected) {
        TabLayout tabs = new TabLayout(requireContext());
        tabs.setTabMode(TabLayout.MODE_SCROLLABLE);
        tabs.setSelectedTabIndicatorColor(BLUE);
        tabs.setSelectedTabIndicatorHeight(dp(2));
        tabs.setTabTextColors(MUTED, BLUE);
        tabs.setBackgroundColor(Color.TRANSPARENT);
        for (String title : titles) tabs.addTab(tabs.newTab().setText(title));
        if (selected > 0 && selected < tabs.getTabCount()) tabs.getTabAt(selected).select();
        return tabs;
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
        section(guestRole == 1 ? tr("Paczki", "Parcels") : tr("Moje paczki", "My parcels"),
                tr("Przesyłki przyjęte przez portiernię", "Deliveries received by the concierge desk"));
        LinearLayout heading = row();
        heading.addView(label(guestRole == 1 ? tr("Paczki w portierni", "Parcels at concierge") :
                tr("Oczekujące na odbiór", "Awaiting pickup"), 15, NAVY, true), params(0, -2, 1));
        heading.addView(pill("1", PALE_BLUE, BLUE), params(-2, -2));
        content.addView(heading);
        addGap(content, 10);
        parcelCard("Mercado Libre", "ML-8841",
                tr("Dzisiaj, 12:40 · Portiernia · Mieszkanie 402", "Today, 12:40 · Concierge desk · Apartment 402"),
                tr("CZEKA NA ODBIÓR", "AWAITING PICKUP"), true);
        parcelCard("Amazon", "AMZ-2290",
                tr("Dzisiaj, 10:15 · Odebrana 11:05 · Mieszkanie 402", "Today, 10:15 · Collected 11:05 · Apartment 402"),
                tr("ODEBRANA", "COLLECTED"), false);
        parcelCard("iFood / Rappi", "FOOD-118",
                tr("Dzisiaj, 09:20 · Dostawa do drzwi", "Today, 09:20 · Delivered to door"),
                tr("DOSTARCZONA DO DRZWI", "DELIVERED TO DOOR"), false);
        if (guestRole == 1) {
            addGap(content, 4);
            content.addView(softAction(tr("Zarejestruj paczkę · podgląd", "Register parcel · preview")));
        }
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
            card.addView(softAction(guestRole == 1
                    ? tr("Wydaj paczkę · podgląd", "Hand over parcel · preview")
                    : tr("Odbiorę · podgląd", "I'll collect it · preview")));
            if (guestRole == 0) {
                addGap(card, 8);
                card.addView(softAction(tr("Autoryzuj odbiór przez sąsiada · podgląd",
                        "Authorise neighbour pickup · preview")));
            }
        }
        content.addView(card);
        addGap(content, 10);
    }

    private void renderBooking(String facility) {
        TabLayout tabs = subTabs(new String[]{tr("Grafik", "Schedule"), tr("Rezerwacje", "Bookings")}, bookingSection);
        content.addView(tabs, params(-1, dp(44)));
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) { bookingSection = tab.getPosition(); renderSelected(); }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });
        addGap(content, 12);
        if (bookingSection == 0) renderBookingSchedule(facility);
        else renderMyBookings(facility);
    }

    private void renderBookingSchedule(String facility) {
        section(tr("Grafik", "Schedule") + " " + facility.toLowerCase(Locale.getDefault()),
                tr("Wybierz dzień, a potem zarezerwuj termin.", "Tap a day, then book a slot."));
        LinearLayout month = card();
        LinearLayout monthHead = row();
        monthHead.addView(label("‹", 22, BLUE, true), params(dp(32), dp(34)));
        monthHead.addView(label(tr("Czerwiec 2023", "June 2023"), 15, NAVY, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        monthHead.addView(label("›", 22, BLUE, true), params(dp(32), dp(34)));
        month.addView(monthHead);
        addGap(month, 10);
        String[] days = {tr("Pn", "Mo"), tr("Wt", "Tu"), tr("Śr", "We"), tr("Cz", "Th"), tr("Pt", "Fr"), tr("So", "Sa"), tr("Nd", "Su")};
        LinearLayout week = row();
        for (String day : days) week.addView(label(day, 10, MUTED, true), new LinearLayout.LayoutParams(0, dp(26), 1));
        month.addView(week);
        int[][] dates = {{0,0,0,1,2,3,4},{5,6,7,8,9,10,11},{12,13,14,15,16,17,18},{19,20,21,22,23,24,25},{26,27,28,29,30,0,0}};
        for (int w = 0; w < dates.length; w++) {
            LinearLayout weekRow = row();
            for (int d = 0; d < 7; d++) {
                int value = dates[w][d];
                TextView cell = label(value == 0 ? "" : String.valueOf(value), 12, value == 12 ? Color.WHITE : TEXT, value == 12);
                cell.setGravity(Gravity.CENTER);
                if (value == 12) cell.setBackground(round(BLUE, 18, BLUE));
                weekRow.addView(cell, new LinearLayout.LayoutParams(0, dp(38), 1));
            }
            month.addView(weekRow);
        }
        addGap(month, 8);
        month.addView(label(tr("Wybrano: 12 czerwca 2023  ·  • rezerwacja", "Selected: 12 June 2023  ·  • booking"), 10, MUTED, false));
        content.addView(month);
        addGap(content, 16);
        content.addView(label(tr("Terminy · Poniedziałek, 12 czerwca", "Slots · Monday, 12 June"), 16, NAVY, true));
        addGap(content, 8);
        boolean pool = facility.equalsIgnoreCase(tr("Basen", "Pool"));
        String[] activities = pool
                ? new String[]{tr("Pływanie torowe", "Lap Swimming"), tr("Aqua aerobik", "Aqua Aerobics"), tr("Pływanie rodzinne", "Family Swim")}
                : new String[]{tr("Joga", "Yoga"), "CrossFit", "Pilates", "Spinning"};
        String[] hours = {"09:00 – 10:00", "10:00 – 11:00", "11:00 – 12:00", "11:00 – 12:00", "11:00 – 12:00"};
        for (int i = 0; i < hours.length; i++) {
            String activity = activities[i % activities.length];
            slotCard(hours[i], activity + " · " + (i == 1 ? tr("Brak miejsc", "Full") : tr("Dostępne", "Available")),
                    i != 1);
        }
    }

    private void renderMyBookings(String facility) {
        section(tr("Moje rezerwacje", "My Bookings"),
                tr("0 rezerwacji · Anulowanie zwalnia termin", "0 bookings · Cancelling frees the slot"));
        LinearLayout empty = card();
        TextView icon = label("▦", 40, MUTED, true);
        icon.setGravity(Gravity.CENTER);
        empty.addView(icon, params(-1, dp(80)));
        TextView title = label(tr("Brak rezerwacji", "No bookings"), 15, NAVY, true);
        title.setGravity(Gravity.CENTER);
        empty.addView(title);
        TextView detail = label(tr("Twoje rezerwacje pojawią się tutaj.", "Your bookings will appear here."), 12, MUTED, false);
        detail.setGravity(Gravity.CENTER);
        empty.addView(detail);
        content.addView(empty);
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
        if (bold) {
            if (poppinsBold == null) poppinsBold = ResourcesCompat.getFont(requireContext(), R.font.poppins_bold);
            view.setTypeface(poppinsBold != null ? poppinsBold : Typeface.DEFAULT_BOLD);
        } else {
            if (poppinsRegular == null) poppinsRegular = ResourcesCompat.getFont(requireContext(), R.font.poppins_regular);
            if (poppinsRegular != null) view.setTypeface(poppinsRegular);
        }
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
