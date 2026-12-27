package pl.mobilemanagement.izarzadca.tabs.parity;

import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;
import androidx.fragment.app.Fragment;

import pl.mobilemanagement.izarzadca.R;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * Visual-only property-management module previews.
 * All content is illustrative; no actions are connected to a backend.
 */
public class ParityModulesFragment extends Fragment {
    private static final String ARG_INITIAL_TAB = "initial_tab";
    private static final String STATE_TAB = "property_preview_selected_tab";
    private static final String STATE_GUEST_ROLE = "property_preview_guest_role";
    private static final String STATE_RESIDENT_GUEST_TAB = "property_preview_resident_guest_tab";
    private static final String STATE_SECURITY_GUEST_TAB = "property_preview_security_guest_tab";
    private static final String STATE_POOL_BOOKING_TAB = "property_preview_pool_booking_tab";
    private static final String STATE_GYM_BOOKING_TAB = "property_preview_gym_booking_tab";
    private static final int NAVY = Color.rgb(15, 23, 42);
    private static final int BLUE = Color.rgb(47, 128, 255);
    private static final int PALE_BLUE = Color.rgb(239, 246, 255);
    private static final int SURFACE = Color.rgb(247, 248, 250);
    private static final int TEXT = Color.rgb(51, 65, 85);
    private static final int MUTED = Color.rgb(100, 116, 139);
    private static final int LINE = Color.rgb(226, 232, 240);
    private static final int CHEVRON = Color.rgb(203, 213, 225);
    private static final int TILE = Color.rgb(241, 245, 249);
    private static final int SOFT = Color.rgb(248, 250, 252);
    private static final int FAINT = Color.rgb(148, 163, 184);
    private static final int CYAN = Color.rgb(0, 198, 255);
    private static final int AMBER = Color.rgb(180, 83, 9);
    private static final int AMBER_SOFT = Color.rgb(255, 251, 235);
    private static final int RED = Color.rgb(225, 29, 72);
    private static final int RED_SOFT = Color.rgb(255, 241, 242);
    private static final int GREEN = Color.rgb(5, 150, 105);
    private static final int GREEN_SOFT = Color.rgb(236, 253, 245);
    private LinearLayout content;
    private int selectedTab;
    private int guestRole;
    private int guestSection;
    private int residentGuestSection;
    private int securityGuestSection;
    private int bookingSection;
    private int poolBookingSection;
    private int gymBookingSection;
    private Typeface poppinsRegular;
    private Typeface poppinsBold;
    private Typeface poppinsMedium;
    private final ScrollView[] scrollRef = new ScrollView[1];

    public static ParityModulesFragment newInstance(int tab) {
        ParityModulesFragment fragment = new ParityModulesFragment();
        Bundle args = new Bundle();
        args.putInt(ARG_INITIAL_TAB, tab);
        fragment.setArguments(args);
        return fragment;
    }

    private String tr(String pl, String en) {
        return "pl".equals(Locale.getDefault().getLanguage()) ? pl : en;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull android.view.LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            selectedTab = savedInstanceState.getInt(STATE_TAB, 0);
            guestRole = savedInstanceState.getInt(STATE_GUEST_ROLE, 0);
            residentGuestSection = savedInstanceState.getInt(STATE_RESIDENT_GUEST_TAB, 0);
            securityGuestSection = savedInstanceState.getInt(STATE_SECURITY_GUEST_TAB, 0);
            poolBookingSection = savedInstanceState.getInt(STATE_POOL_BOOKING_TAB, 0);
            gymBookingSection = savedInstanceState.getInt(STATE_GYM_BOOKING_TAB, 0);
            guestSection = guestRole == 0 ? residentGuestSection : securityGuestSection;
        } else if (getArguments() != null) {
            selectedTab = Math.max(0, Math.min(3, getArguments().getInt(ARG_INITIAL_TAB, 0)));
        }
        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(SURFACE);
        root.setPadding(dp(16), dp(12), dp(16), 0);

        LinearLayout tabs = pillTabs(
                new String[]{tr("Głosowania", "Voting"), tr("Goście", "Guests"), tr("Basen", "Pool"), tr("Siłownia", "Gym")},
                selectedTab, index -> {
                    selectedTab = index;
                    renderSelected();
                    if (scrollRef[0] != null) scrollRef[0].scrollTo(0, 0);
                });
        root.addView(tabs, params(-1, dp(46)));

        ScrollView scroll = new ScrollView(requireContext());
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(16), 0, dp(32));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(-1, 0, 1);
        scrollLp.topMargin = dp(8);
        root.addView(scroll, scrollLp);
        scrollRef[0] = scroll;
        renderSelected();
        return root;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt(STATE_TAB, selectedTab);
        outState.putInt(STATE_GUEST_ROLE, guestRole);
        outState.putInt(STATE_RESIDENT_GUEST_TAB, residentGuestSection);
        outState.putInt(STATE_SECURITY_GUEST_TAB, securityGuestSection);
        outState.putInt(STATE_POOL_BOOKING_TAB, poolBookingSection);
        outState.putInt(STATE_GYM_BOOKING_TAB, gymBookingSection);
        super.onSaveInstanceState(outState);
    }

    private void renderSelected() {
        content.removeAllViews();
        if (selectedTab == 0) {
            requireActivity().setTitle(tr("Głosowania", "Voting"));
            renderVoting();
        } else if (selectedTab == 1) {
            requireActivity().setTitle(tr("Goście QR + Paczki", "Guests QR + Parcels"));
            renderGuests();
        } else if (selectedTab == 2) {
            requireActivity().setTitle(tr("Basen", "Pool"));
            renderBooking(tr("Basen", "Pool"));
        } else {
            requireActivity().setTitle(tr("Siłownia", "Gym"));
            renderBooking(tr("Siłownia", "Gym"));
        }
    }

    private void renderVoting() {
        section(tr("Głosowania", "Voting"), tr("3 głosowania", "3 votings"));
        chips(new String[]{tr("Wszystkie", "All"), tr("Aktywne", "Active"), tr("Zakończone", "Finished")}, 0);
        content.addView(label(tr("Wyświetlane wszystkie 3 głosowania · Filtr: Wszystkie",
                "Showing all 3 votings · Filter: All"), 11, MUTED, false));
        addGap(content, 12);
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
        boolean finished = kind.equalsIgnoreCase(tr("WYNIKI", "RESULTS"));
        head.addView(pill(kind, finished ? TILE : PALE_BLUE, finished ? MUTED : BLUE), params(-2, -2));
        card.addView(head);
        addGap(card, 4);
        card.addView(mediumLabel(question, choice ? 12 : 13, choice ? MUTED : TEXT));
        if (!choice && voters >= 0) {
            addGap(card, 4);
            card.addView(label(tr("♙  Liczba głosujących: ", "♙  Number of voters: ") + voters, 11, MUTED, false));
        }
        addGap(card, 12);
        for (int i = 0; i < options.length; i++) {
            if (choice) {
                LinearLayout option = row();
                option.setPadding(dp(14), dp(14), dp(14), dp(14));
                option.setBackground(round(Color.WHITE, 16, LINE));
                TextView mark = label(multiple ? "□" : "○", 20, FAINT, false);
                option.addView(mark, params(dp(20), dp(20)));
                LinearLayout.LayoutParams optionText = params(0, -2, 1);
                optionText.leftMargin = dp(12);
                option.addView(label(options[i], 14, TEXT, true), optionText);
                card.addView(option);
                addGap(card, 8);
            } else {
                LinearLayout line = row();
                line.addView(label(options[i], 12, TEXT, true), params(0, -2, 1));
                line.addView(label(values[i] + "%", 12, NAVY, true), params(-2, -2));
                card.addView(line);
                addGap(card, 5);
                card.addView(progress(values[i], i == 0 ? BLUE : FAINT));
                if (i < options.length - 1) addGap(card, 10);
            }
        }
        if (choice) {
            TextView vote = label(tr("Głosuj", "Vote"), 13, Color.WHITE, true);
            vote.setGravity(Gravity.CENTER);
            vote.setBackground(round(CHEVRON, 16, CHEVRON));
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
        LinearLayout roles = pillTabs(
                new String[]{tr("Mieszkaniec", "Resident"), tr("Security / Portier", "Security / Concierge")},
                guestRole, index -> {
                    guestRole = index;
                    guestSection = guestRole == 0 ? residentGuestSection : securityGuestSection;
                    rerenderGuests();
                });
        content.addView(roles, params(-1, dp(46)));
        String[] sections = guestRole == 0
                ? new String[]{tr("Goście", "Guests"), tr("Paczki", "Parcels"), tr("Historia", "History")}
                : new String[]{tr("Skanuj QR", "Scan QR"), tr("Goście dziś", "Guests today"), tr("Paczki", "Parcels"), tr("Historia", "History")};
        if (guestSection >= sections.length) guestSection = 0;
        LinearLayout inner = pillTabs(sections, guestSection, index -> {
            guestSection = index;
            if (guestRole == 0) residentGuestSection = index;
            else securityGuestSection = index;
            rerenderGuests();
        });
        LinearLayout.LayoutParams innerLp = params(-1, dp(46));
        innerLp.topMargin = dp(8);
        content.addView(inner, innerLp);
        addGap(content, 16);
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
        LinearLayout heading = row();
        LinearLayout title = new LinearLayout(requireContext());
        title.setOrientation(LinearLayout.VERTICAL);
        title.addView(label(tr("Goście QR", "Guests QR"), 20, NAVY, true));
        title.addView(label(tr("Zaproszenia dla Twoich gości.", "Invitations for your guests."), 12, MUTED, false));
        heading.addView(title, params(0, -2, 1));
        heading.addView(primaryAction(tr("Zaproś gościa", "Invite guest"), 38), params(-2, dp(38)));
        content.addView(heading);
        addGap(content, 14);

        LinearLayout active = card();
        LinearLayout top = row();
        top.addView(label(tr("Aktywne zaproszenia", "Active invitations"), 16, NAVY, true), params(0, -2, 1));
        top.addView(pill("3", PALE_BLUE, BLUE), params(-2, -2));
        active.addView(top);
        addGap(active, 12);
        inviteRow(active, "Maria Silva",
                tr("Dzisiaj, 18:00–22:00 · Gość · 1 os. · Mieszkanie 402",
                        "Today, 18:00–22:00 · Guest · 1 person · Apartment 402"),
                tr("QR aktywny", "QR active"), GREEN, GREEN_SOFT);
        inviteRow(active, "João Pereira",
                tr("Jutro, 10:00–12:00 · Gość · 2 os. · Mieszkanie 402",
                        "Tomorrow, 10:00–12:00 · Guest · 2 people · Apartment 402"),
                tr("QR aktywny", "QR active"), GREEN, GREEN_SOFT);
        inviteRow(active, "Anna Kowalska",
                tr("Sobota, 14:00 · Gość · 1 os. · Mieszkanie 402",
                        "Saturday, 14:00 · Guest · 1 person · Apartment 402"),
                tr("Oczekuje", "Pending"), AMBER, AMBER_SOFT);
        content.addView(active);
    }

    private void inviteRow(LinearLayout parent, String name, String detail, String status,
                           int statusColor, int statusBackground) {
        LinearLayout item = panel(Color.WHITE, 16, LINE);
        LinearLayout head = row();
        head.addView(label(name, 14, NAVY, true), params(0, -2, 1));
        head.addView(pill(status, statusBackground, statusColor), params(-2, -2));
        item.addView(head);
        addGap(item, 5);
        item.addView(label(detail, 11, MUTED, false));
        addGap(item, 10);
        LinearLayout actions = row();
        actions.addView(softAction(tr("Pokaż QR", "Show QR")), params(0, dp(40), 1));
        LinearLayout.LayoutParams cancelLp = params(0, dp(40), 1);
        cancelLp.leftMargin = dp(8);
        actions.addView(dangerAction(tr("Anuluj", "Cancel")), cancelLp);
        item.addView(actions);
        parent.addView(item);
        addGap(parent, 10);
    }

    private void renderGuestScan() {
        section(tr("Skanuj QR", "Scan QR"), null);
        FrameLayout scanner = new FrameLayout(requireContext());
        scanner.setBackground(round(NAVY, 22, NAVY));
        scanner.setClipToOutline(true);
        LinearLayout scannerInfo = new LinearLayout(requireContext());
        scannerInfo.setOrientation(LinearLayout.VERTICAL);
        scannerInfo.setGravity(Gravity.CENTER);
        scannerInfo.setPadding(dp(32), dp(20), dp(32), dp(20));
        scannerInfo.addView(label("▦", 38, Color.rgb(203, 213, 225), true));
        TextView scanTitle = label(tr("Skieruj kamerę na kod QR gościa", "Point the camera at the guest's QR code"), 13, Color.WHITE, true);
        scanTitle.setGravity(Gravity.CENTER);
        scannerInfo.addView(scanTitle);
        TextView scanState = label(tr("Latarka wyłączona", "Flashlight off"), 11, Color.rgb(203, 213, 225), false);
        scanState.setGravity(Gravity.CENTER);
        scannerInfo.addView(scanState);
        FrameLayout.LayoutParams infoLp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        scanner.addView(scannerInfo, infoLp);
        scanner.addView(new ScannerOverlayView(), new FrameLayout.LayoutParams(-1, -1));
        content.addView(scanner, params(-1, dp(240)));
        addGap(content, 10);
        LinearLayout controls = row();
        controls.addView(softAction(tr("Włącz latarkę", "Turn flashlight on")), params(0, dp(48), 1));
        LinearLayout.LayoutParams simulateLp = params(0, dp(48), 1);
        simulateLp.leftMargin = dp(8);
        controls.addView(primaryAction(tr("Symuluj skan", "Simulate scan"), 48), simulateLp);
        content.addView(controls);
        addGap(content, 10);
        LinearLayout manual = row();
        TextView code = label(tr("Wpisz kod ręcznie — np. Maria Silva", "Enter code manually — e.g. Maria Silva"), 12, FAINT, false);
        code.setPadding(dp(14), 0, dp(10), 0);
        code.setBackground(round(Color.WHITE, 12, LINE));
        manual.addView(code, params(0, dp(48), 1));
        LinearLayout.LayoutParams searchLp = params(-2, dp(48));
        searchLp.leftMargin = dp(8);
        manual.addView(softAction(tr("Szukaj", "Search")), searchLp);
        content.addView(manual);
        content.addView(label(tr("Podgląd skanera QR — bez dostępu do aparatu.", "QR scanner preview — camera access is disabled."), 11, MUTED, false));
    }

    private void renderGuestToday() {
        section(tr("Goście dziś", "Guests today"), tr("3 gości na liście.", "3 guests on the list."));
        guestStatusCard("Maria Silva", tr("Mieszkanie 402 · Dzisiaj, 18:00–22:00", "Apartment 402 · Today, 18:00–22:00"),
                tr("QR aktywny", "QR active"), tr("Wpuść", "Admit"), tr("Szczegóły", "Details"));
        guestStatusCard("João Pereira", tr("Mieszkanie 402 · Jutro, 10:00–12:00", "Apartment 402 · Tomorrow, 10:00–12:00"),
                tr("QR aktywny", "QR active"), tr("Wpuść", "Admit"), tr("Szczegóły", "Details"));
        guestStatusCard("Anna Kowalska", tr("Mieszkanie 402 · Sobota, 14:00", "Apartment 402 · Saturday, 14:00"),
                tr("Oczekuje", "Pending"), tr("Wpuść", "Admit"), tr("Szczegóły", "Details"));
    }

    private void guestStatusCard(String name, String detail, String status, String primary, String secondary) {
        LinearLayout box = card();
        LinearLayout head = row();
        head.addView(label(name, 14, NAVY, true), params(0, -2, 1));
        int[] statusStyle = statusStyle(status);
        head.addView(pill(status, statusStyle[1], statusStyle[0]), params(-2, -2));
        box.addView(head);
        addGap(box, 6);
        box.addView(label(detail, 12, MUTED, false));
        addGap(box, 10);
        LinearLayout actions = row();
        actions.addView(softAction(primary), params(0, dp(40), 1));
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
                tr("Dziś, 12:40", "Today, 12:40"), tr("Oczekuje", "Pending"));
        historyCard(tr("Paczka Amazon odebrana", "Amazon parcel collected"),
                tr("Paczka #AMZ-2290 · Mieszkanie 402", "Parcel #AMZ-2290 · Apartment 402"),
                tr("Dziś, 11:05", "Today, 11:05"), tr("Odebrana", "Collected"));
        historyCard(tr("Zaproszenie utworzone", "Invitation created"),
                "Maria Silva · 21.12.2026 · 18:00–22:00",
                tr("Dziś, 09:00", "Today, 09:00"), tr("QR aktywny", "QR active"));
    }

    private void historyCard(String title, String detail, String time, String status) {
        LinearLayout box = card();
        LinearLayout head = row();
        head.addView(label(title, 14, NAVY, true), params(0, -2, 1));
        int[] statusStyle = statusStyle(status);
        head.addView(pill(status, statusStyle[1], statusStyle[0]), params(-2, -2));
        box.addView(head);
        addGap(box, 6);
        box.addView(label(detail, 12, TEXT, false));
        addGap(box, 4);
        box.addView(label(time, 11, MUTED, false));
        content.addView(box);
        addGap(content, 10);
    }

    private int[] statusStyle(String status) {
        String value = status.toUpperCase(Locale.ROOT);
        if (value.contains("AKTYWNY") || value.contains("ACTIVE") || value.contains("ODEBRANA") || value.contains("COLLECTED"))
            return new int[]{GREEN, GREEN_SOFT};
        if (value.contains("OCZEKUJE") || value.contains("PENDING") || value.contains("CZEKA") || value.contains("WAITING"))
            return new int[]{AMBER, AMBER_SOFT};
        if (value.contains("ANULOW") || value.contains("CANCEL"))
            return new int[]{RED, RED_SOFT};
        if (value.contains("W ŚRODKU") || value.contains("INSIDE") || value.contains("DOSTARCZ") || value.contains("DELIVERED"))
            return new int[]{BLUE, PALE_BLUE};
        return new int[]{MUTED, TILE};
    }

    private final class ScannerOverlayView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ScannerOverlayView() {
            super(requireContext());
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(4));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            float inset = dp(20);
            float length = dp(28);
            float right = getWidth() - inset;
            float bottom = getHeight() - inset;
            canvas.drawLine(inset, inset + length, inset, inset, paint);
            canvas.drawLine(inset, inset, inset + length, inset, paint);
            canvas.drawLine(right - length, inset, right, inset, paint);
            canvas.drawLine(right, inset, right, inset + length, paint);
            canvas.drawLine(inset, bottom - length, inset, bottom, paint);
            canvas.drawLine(inset, bottom, inset + length, bottom, paint);
            canvas.drawLine(right - length, bottom, right, bottom, paint);
            canvas.drawLine(right, bottom - length, right, bottom, paint);
            paint.setColor(CYAN);
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeWidth(dp(3));
            canvas.drawRoundRect(dp(32), dp(40), getWidth() - dp(32), dp(43), dp(2), dp(2), paint);
        }
    }

    private interface TabSelection { void onSelected(int index); }

    private LinearLayout pillTabs(String[] titles, int selected, TabSelection selection) {
        LinearLayout container = new LinearLayout(requireContext());
        container.setOrientation(LinearLayout.HORIZONTAL);
        container.setGravity(Gravity.CENTER);
        container.setPadding(dp(4), dp(4), dp(4), dp(4));
        container.setBackground(round(TILE, 16, TILE));
        for (int i = 0; i < titles.length; i++) {
            final int index = i;
            TextView tab = label(titles[i].toUpperCase(Locale.getDefault()), 11,
                    i == selected ? Color.WHITE : MUTED, true);
            tab.setGravity(Gravity.CENTER);
            tab.setMaxLines(1);
            tab.setPadding(dp(4), 0, dp(4), 0);
            if (i == selected) {
                GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{BLUE, CYAN});
                gradient.setCornerRadius(dp(14));
                tab.setBackground(gradient);
                tab.setElevation(dp(4));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            if (i > 0) lp.leftMargin = dp(2);
            container.addView(tab, lp);
            tab.setOnClickListener(v -> selection.onSelected(index));
        }
        return container;
    }

    private View primaryAction(String text, int height) {
        TextView view = label(text, 12, Color.WHITE, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{BLUE, CYAN});
        gradient.setCornerRadius(dp(Math.min(16, height / 2)));
        view.setBackground(gradient);
        view.setElevation(dp(3));
        return view;
    }

    private View dangerAction(String text) {
        TextView view = label(text, 13, RED, true);
        view.setGravity(Gravity.CENTER);
        view.setBackground(round(RED_SOFT, 12, RED_SOFT));
        return view;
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
        LinearLayout heading = row();
        LinearLayout title = new LinearLayout(requireContext());
        title.setOrientation(LinearLayout.VERTICAL);
        if (guestRole == 1) {
            title.addView(label(tr("Paczki", "Parcels"), 20, NAVY, true));
            heading.addView(title, params(0, -2, 1));
            heading.addView(primaryAction(tr("Zarejestruj paczkę", "Register parcel"), 38), params(-2, dp(38)));
        } else {
            title.addView(label(tr("Moje paczki", "My parcels"), 20, NAVY, true));
            title.addView(label(tr("1 czeka na odbiór", "1 waiting for collection"), 12, MUTED, false));
            heading.addView(title, params(0, -2, 1));
            heading.addView(pill(tr("1 OCZEKUJE", "1 WAITING"), AMBER_SOFT, AMBER), params(-2, -2));
        }
        content.addView(heading);
        addGap(content, 14);
        parcelCard("Mercado Libre", "ML-8841",
                guestRole == 1
                        ? tr("Mieszkanie 402 · Przyjęta dzisiaj, 12:40", "Apartment 402 · Received today, 12:40")
                        : tr("Paczka #ML-8841 · Mieszkanie 402\nPrzyjęta przez portiernię dzisiaj, 12:40", "Parcel #ML-8841 · Apartment 402\nReceived by concierge today, 12:40"),
                tr("Czeka na odbiór", "Awaiting pickup"), true);
        parcelCard("Amazon", "AMZ-2290",
                guestRole == 1
                        ? tr("Mieszkanie 402 · Przyjęta dzisiaj, 10:15", "Apartment 402 · Received today, 10:15")
                        : tr("Paczka #AMZ-2290 · Mieszkanie 402\nOdebrana przez portiernię dzisiaj, 10:15", "Parcel #AMZ-2290 · Apartment 402\nReceived by concierge today, 10:15"),
                tr("Odebrana", "Collected"), false);
        parcelCard("iFood / Rappi", "FOOD-118",
                guestRole == 1
                        ? tr("Mieszkanie 402 · Dostawa dzisiaj, 09:20", "Apartment 402 · Delivered today, 09:20")
                        : tr("Mieszkanie 402 · Dostawa dzisiaj, 09:20", "Apartment 402 · Delivered today, 09:20"),
                tr("Dostarczona do drzwi", "Delivered to door"), false);
    }

    private void parcelCard(String sender, String tracking, String detail, String status, boolean waiting) {
        LinearLayout box = card();
        LinearLayout head = row();
        String heading = guestRole == 1 ? sender + " · #" + tracking : sender;
        head.addView(label(heading, 14, NAVY, true), params(0, -2, 1));
        int statusColor = waiting ? AMBER : status.contains("ODEBRANA") || status.contains("COLLECTED") ? GREEN : BLUE;
        int statusBackground = waiting ? AMBER_SOFT : statusColor == GREEN ? GREEN_SOFT : PALE_BLUE;
        head.addView(pill(status, statusBackground, statusColor), params(-2, -2));
        box.addView(head);
        addGap(box, 6);
        if (guestRole == 0) box.addView(label(tr("Paczka #", "Parcel #") + tracking + " · " + tr("Mieszkanie 402", "Apartment 402"), 12, TEXT, false));
        box.addView(label(detail, 11, MUTED, false));
        if (waiting) {
            addGap(box, 12);
            box.addView(primaryAction(guestRole == 1
                    ? tr("Wydaj", "Hand over") : tr("Odbiorę", "I'll collect it"), 44));
            if (guestRole == 0) {
                addGap(box, 8);
                box.addView(softAction(tr("Autoryzuj odbiór przez sąsiada", "Authorise pickup by a neighbour")));
            }
        } else if (statusColor == GREEN) {
            addGap(box, 6);
            box.addView(label(tr("Odebrana · Podpis potwierdzony", "Collected · Signature confirmed"), 12, GREEN, true));
        }
        content.addView(box);
        addGap(content, 10);
    }

    private void renderBooking(String facility) {
        boolean pool = facility.equalsIgnoreCase(tr("Basen", "Pool"));
        bookingSection = pool ? poolBookingSection : gymBookingSection;
        LinearLayout tabs = pillTabs(new String[]{tr("Grafik", "Schedule"), tr("Rezerwacje", "Bookings")},
                bookingSection, index -> {
                    bookingSection = index;
                    if (pool) poolBookingSection = index;
                    else gymBookingSection = index;
                    renderSelected();
                });
        content.addView(tabs, params(-1, dp(46)));
        addGap(content, 16);
        if (bookingSection == 0) renderBookingSchedule(facility);
        else renderMyBookings(facility);
    }

    private void renderBookingSchedule(String facility) {
        LinearLayout heading = row();
        LinearLayout title = new LinearLayout(requireContext());
        title.setOrientation(LinearLayout.VERTICAL);
        title.addView(label(facility.equalsIgnoreCase(tr("Basen", "Pool"))
                ? tr("Grafik basenu", "Pool schedule") : tr("Grafik siłowni", "Gym schedule"), 20, NAVY, true));
        title.addView(label(tr("Wybierz dzień, a potem zarezerwuj termin.", "Tap a day, then book a slot."), 12, MUTED, false));
        heading.addView(title, params(0, -2, 1));
        heading.addView(primaryAction(tr("Rezerwuj", "Book"), 38), params(-2, dp(38)));
        content.addView(heading);
        addGap(content, 14);

        LinearLayout month = card();
        LinearLayout monthHead = row();
        TextView previous = label("‹", 22, NAVY, true);
        previous.setGravity(Gravity.CENTER);
        previous.setBackground(round(SOFT, 17, SOFT));
        monthHead.addView(previous, params(dp(34), dp(34)));
        TextView monthTitle = label(tr("Czerwiec 2023", "June 2023"), 15, NAVY, true);
        monthTitle.setGravity(Gravity.CENTER);
        monthHead.addView(monthTitle, params(0, -2, 1));
        TextView next = label("›", 22, NAVY, true);
        next.setGravity(Gravity.CENTER);
        next.setBackground(round(SOFT, 17, SOFT));
        monthHead.addView(next, params(dp(34), dp(34)));
        month.addView(monthHead);
        addGap(month, 14);

        String[] days = {tr("Pn", "Mo"), tr("Wt", "Tu"), tr("Śr", "We"), tr("Cz", "Th"), tr("Pt", "Fr"), tr("So", "Sa"), tr("Nd", "Su")};
        LinearLayout week = row();
        for (String day : days) {
            TextView dayLabel = label(day, 11, FAINT, true);
            dayLabel.setGravity(Gravity.CENTER);
            week.addView(dayLabel, new LinearLayout.LayoutParams(0, dp(26), 1));
        }
        month.addView(week);
        int[][] dates = {{0,0,0,1,2,3,4},{5,6,7,8,9,10,11},{12,13,14,15,16,17,18},{19,20,21,22,23,24,25},{26,27,28,29,30,0,0}};
        for (int w = 0; w < dates.length; w++) {
            LinearLayout weekRow = row();
            for (int d = 0; d < 7; d++) {
                int value = dates[w][d];
                LinearLayout cell = new LinearLayout(requireContext());
                cell.setGravity(Gravity.CENTER);
                cell.setOrientation(LinearLayout.VERTICAL);
                TextView day = label(value == 0 ? "" : String.valueOf(value), 13, value == 12 ? Color.WHITE : NAVY, true);
                day.setGravity(Gravity.CENTER);
                cell.addView(day, params(-1, dp(28)));
                if (value == 12) {
                    GradientDrawable selected = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                            new int[]{BLUE, CYAN});
                    selected.setCornerRadius(dp(20));
                    cell.setBackground(selected);
                    cell.setElevation(dp(4));
                }
                weekRow.addView(cell, new LinearLayout.LayoutParams(0, dp(40), 1));
            }
            month.addView(weekRow);
        }
        addGap(month, 10);
        TextView footer = label(tr("Wybrano: 12 czerwca 2023  ·  Kropka = rezerwacja",
                "Selected: 12 June 2023  ·  Dot = booking"), 11, MUTED, false);
        footer.setGravity(Gravity.CENTER);
        month.addView(footer);
        content.addView(month);
        addGap(content, 16);
        content.addView(label(tr("Terminy · 12 czerwca 2023", "Slots · 12 June 2023"), 16, NAVY, true));
        addGap(content, 12);

        boolean pool = facility.equalsIgnoreCase(tr("Basen", "Pool"));
        String[] activities = pool
                ? new String[]{tr("Pływanie torowe", "Lap Swimming"), tr("Aqua aerobik", "Aqua Aerobics"), tr("Pływanie rodzinne", "Family Swim")}
                : new String[]{tr("Joga", "Yoga"), "CrossFit", "Pilates", "Spinning"};
        int[] hours = {9, 10, 11, 11, 11};
        int[] activityIndexes = {0, 1, 2, 0, 1};
        for (int i = 0; i < hours.length; i++) {
            boolean full = i == 0;
            slotCard(timeRange(hours[i]), activities[activityIndexes[i]], full);
        }
    }

    private String timeRange(int hour) {
        return String.format(Locale.getDefault(), "%02d:00 – %02d:00", hour, hour + 1);
    }

    private void renderMyBookings(String facility) {
        section(tr("Moje rezerwacje", "My Bookings"),
                facility.equalsIgnoreCase(tr("Basen", "Pool"))
                        ? tr("0 rezerwacji basenu · Anulowanie zwalnia termin", "0 pool bookings · Cancelling frees the slot")
                        : tr("0 rezerwacji siłowni · Anulowanie zwalnia termin", "0 gym bookings · Cancelling frees the slot"));
        LinearLayout empty = new LinearLayout(requireContext());
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(20), dp(28), dp(20), dp(28));
        empty.setBackground(round(SOFT, 18, Color.TRANSPARENT));
        TextView icon = label("▦", 36, FAINT, true);
        icon.setGravity(Gravity.CENTER);
        empty.addView(icon, params(-1, dp(64)));
        TextView title = label(tr("Brak rezerwacji", "No bookings yet"), 15, NAVY, true);
        title.setGravity(Gravity.CENTER);
        empty.addView(title);
        TextView detail = label(tr("Wybierz termin w Grafiku i stuknij Rezerwuj.",
                "Pick a slot in Schedule and tap Book."), 12, MUTED, false);
        detail.setGravity(Gravity.CENTER);
        empty.addView(detail);
        content.addView(empty);
    }

    private void slotCard(String time, String activity, boolean full) {
        LinearLayout box = card();
        LinearLayout line = row();
        LinearLayout left = new LinearLayout(requireContext());
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(label(time, 14, NAVY, true));
        addGap(left, 2);
        left.addView(label(activity, 12, MUTED, false));
        line.addView(left, params(0, -2, 1));
        line.addView(full ? pill(tr("Brak miejsc", "Full"), TILE, FAINT)
                : primaryAction(tr("Rezerwuj", "Book"), 36), params(-2, dp(36)));
        box.addView(line);
        content.addView(box);
        addGap(content, 10);
    }

    private void section(String title, String subtitle) {
        content.addView(label(title, 20, NAVY, true));
        if (subtitle != null && !subtitle.isEmpty()) {
            addGap(content, 2);
            content.addView(label(subtitle, 12, MUTED, false));
        }
        addGap(content, 14);
    }

    private void chips(String[] values, int selected) {
        HorizontalScrollView scroll = new HorizontalScrollView(requireContext());
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout line = row();
        for (int i = 0; i < values.length; i++) {
            TextView chip = label(values[i], 12, i == selected ? Color.WHITE : MUTED, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(14), 0, dp(14), 0);
            GradientDrawable background = i == selected
                    ? new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{BLUE, CYAN})
                    : round(Color.WHITE, 18, LINE);
            background.setCornerRadius(dp(18));
            if (i == selected) chip.setElevation(dp(3));
            chip.setBackground(background);
            LinearLayout.LayoutParams lp = params(-2, dp(36));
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
        LinearLayout box = panel(Color.WHITE, 22, TILE);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.setElevation(dp(3));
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
        TextView view = label(text, 11, foreground, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(10), dp(4), dp(10), dp(4));
        view.setBackground(round(background, 20, background));
        return view;
    }

    private View softAction(String text) {
        TextView view = label(text, 13, BLUE, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(12), dp(10), dp(12), dp(10));
        view.setBackground(round(PALE_BLUE, 16, PALE_BLUE));
        return view;
    }

    private View progress(int percent, int tint) {
        LinearLayout track = new LinearLayout(requireContext());
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(round(LINE, 8, LINE));
        track.setClipToOutline(true);
        View fill = new View(requireContext());
        fill.setBackground(round(tint, 8, tint));
        track.addView(fill, new LinearLayout.LayoutParams(0, dp(10), percent));
        View remainder = new View(requireContext());
        track.addView(remainder, new LinearLayout.LayoutParams(0, dp(10), 100 - percent));
        return track;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(requireContext());
        view.setText(text);
        view.setTextSize(size);
        view.setIncludeFontPadding(false);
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

    private TextView mediumLabel(String text, int size, int color) {
        TextView view = label(text, size, color, false);
        if (poppinsMedium == null) poppinsMedium = ResourcesCompat.getFont(requireContext(), R.font.poppins_medium);
        if (poppinsMedium != null) view.setTypeface(poppinsMedium);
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
