package pl.mobilemanagement.izarzadca.tabs.parity;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.tabs.TabLayout;

import java.util.Locale;

public class ParityModulesFragment extends Fragment {
    private static final String STATE_TAB = "parity_selected_tab";
    private LinearLayout content;
    private int selectedTab = 0;

    private String tr(String pl, String en) {
        return "pl".equals(Locale.getDefault().getLanguage()) ? pl : en;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull android.view.LayoutInflater inflater,
                             @Nullable android.view.ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            selectedTab = savedInstanceState.getInt(STATE_TAB, 0);
        }

        LinearLayout root = new LinearLayout(requireContext());
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(16));
        root.setBackgroundColor(0xFFF5F7FA);

        TextView notice = new TextView(requireContext());
        notice.setText(tr("WERSJA ROBOCZA • dane przykładowe • bez zapisu na serwerze",
                "WORK IN PROGRESS • sample data • not saved to server"));
        notice.setTextColor(0xFF315B8F);
        notice.setTextSize(11);
        notice.setPadding(dp(12), dp(10), dp(12), dp(10));
        notice.setBackgroundColor(0xFFE7F0FA);
        root.addView(notice);

        TabLayout tabs = new TabLayout(requireContext());
        tabs.setTabMode(TabLayout.MODE_FIXED);
        tabs.addTab(tabs.newTab().setText(tr("Głosowania", "Voting")));
        tabs.addTab(tabs.newTab().setText(tr("Goście", "Guests")));
        tabs.addTab(tabs.newTab().setText(tr("Rezerwacje", "Booking")));
        root.addView(tabs);

        ScrollView scroll = new ScrollView(requireContext());
        content = new LinearLayout(requireContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(12), 0, dp(12));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) {
                selectedTab = tab.getPosition();
                renderSelected();
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });
        tabs.getTabAt(Math.max(0, Math.min(selectedTab, 2))).select();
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
        else renderBooking();
    }

    private void renderVoting() {
        heading(tr("Głosowania wspólnoty", "Community voting"));
        card(tr("Wybór terminu zebrania", "Choose the community meeting date"),
                tr("Głosowanie przykładowe • aktywne", "Sample poll • active"));
        RadioGroup choices = new RadioGroup(requireContext());
        choices.setOrientation(RadioGroup.VERTICAL);
        choices.addView(radio(tr("Poniedziałek, 18:00", "Monday, 6:00 PM")));
        choices.addView(radio(tr("Wtorek, 18:00", "Tuesday, 6:00 PM")));
        choices.addView(radio(tr("Środa, 19:00", "Wednesday, 7:00 PM")));
        content.addView(choices);
        action(tr("Oddaj głos (podgląd)", "Submit vote (preview)"),
                () -> {
                    if (choices.getCheckedRadioButtonId() == -1) {
                        toast(tr("Wybierz odpowiedź.", "Select an option first."));
                    } else {
                        toast(tr("Podgląd: głos nie został wysłany ani zapisany.",
                                "Preview only: vote was not submitted or saved."));
                    }
                });
        card(tr("Wyniki poprzedniego głosowania", "Previous poll results"),
                tr("Opcja A — 52%\nOpcja B — 31%\nOpcja C — 17%\nDane przykładowe; integracja z API do wykonania.",
                        "Option A — 52%\nOption B — 31%\nOption C — 17%\nSample data; API integration pending."));
    }

    private void renderGuests() {
        heading(tr("Goście i paczki", "Guests and parcels"));
        card(tr("Zaproszenia", "Invitations"),
                tr("Przykładowe zaproszenie • QR nieaktywny", "Sample invitation • QR inactive"));
        card(tr("Paczki", "Parcels"),
                tr("Przykładowa przesyłka • oczekuje na odbiór",
                        "Sample parcel • awaiting pickup"));
        heading(tr("Nowe zaproszenie", "New invitation"));
        EditText guest = field(tr("Imię i nazwisko gościa", "Guest full name"));
        EditText visit = field(tr("Data i godzina wizyty", "Visit date and time"));
        EditText type = field(tr("Typ: gość / dostawa / serwis", "Type: guest / delivery / service"));
        action(tr("Utwórz zaproszenie (podgląd)", "Create invitation (preview)"),
                () -> {
                    if (guest.getText().toString().trim().isEmpty()
                            || visit.getText().toString().trim().isEmpty()
                            || type.getText().toString().trim().isEmpty()) {
                        toast(tr("Uzupełnij wszystkie pola.", "Complete all fields."));
                    } else {
                        toast(tr("Podgląd: zaproszenie i kod QR wymagają integracji z backendem.",
                                "Preview only: invitation and QR code require backend integration."));
                    }
                });
    }

    private void renderBooking() {
        heading(tr("Rezerwacje obiektów", "Facility bookings"));
        card(tr("Basen", "Swimming pool"),
                tr("Przykładowe godziny: 09:00, 10:00, 11:00, 16:00",
                        "Sample slots: 9 AM, 10 AM, 11 AM, 4 PM"));
        card(tr("Siłownia", "Gym"),
                tr("Przykładowe godziny: 07:00, 08:00, 17:00, 18:00",
                        "Sample slots: 7 AM, 8 AM, 5 PM, 6 PM"));
        heading(tr("Nowa rezerwacja", "New booking"));
        EditText date = field(tr("Data rezerwacji", "Booking date"));
        EditText time = field(tr("Godzina", "Time"));
        RadioGroup facility = new RadioGroup(requireContext());
        facility.setOrientation(RadioGroup.HORIZONTAL);
        facility.addView(radio(tr("Basen", "Pool")));
        facility.addView(radio(tr("Siłownia", "Gym")));
        content.addView(facility);
        action(tr("Zarezerwuj (podgląd)", "Book (preview)"),
                () -> {
                    if (date.getText().toString().trim().isEmpty()
                            || time.getText().toString().trim().isEmpty()
                            || facility.getCheckedRadioButtonId() == -1) {
                        toast(tr("Wybierz obiekt i uzupełnij datę oraz godzinę.",
                                "Select a facility and enter date and time."));
                    } else {
                        toast(tr("Podgląd: rezerwacja nie została zapisana.",
                                "Preview only: booking was not saved."));
                    }
                });
        card(tr("Moje rezerwacje", "My bookings"),
                tr("Brak danych z serwera — lista demonstracyjna.",
                        "No server data — demonstration list only."));
    }

    private void heading(String text) {
        TextView view = new TextView(requireContext());
        view.setText(text);
        view.setTextColor(0xFF173B66);
        view.setTextSize(19);
        view.setTypeface(null, 1);
        view.setPadding(0, dp(10), 0, dp(10));
        content.addView(view);
    }

    private void card(String title, String detail) {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        box.setBackgroundColor(0xFFFFFFFF);
        TextView name = new TextView(requireContext());
        name.setText(title);
        name.setTextColor(0xFF173B66);
        name.setTextSize(15);
        name.setTypeface(null, 1);
        box.addView(name);
        TextView body = new TextView(requireContext());
        body.setText(detail);
        body.setTextColor(0xFF5C6673);
        body.setTextSize(13);
        body.setPadding(0, dp(6), 0, 0);
        box.addView(body);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        content.addView(box, lp);
    }

    private RadioButton radio(String label) {
        RadioButton button = new RadioButton(requireContext());
        button.setText(label);
        button.setTextColor(0xFF25364A);
        return button;
    }

    private EditText field(String hint) {
        EditText input = new EditText(requireContext());
        input.setSingleLine(true);
        input.setTextSize(14);
        input.setHint(hint);
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        input.setBackgroundColor(0xFFFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        content.addView(input, lp);
        return input;
    }

    private void action(String label, View.OnClickListener callback) {
        Button button = new Button(requireContext());
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(callback);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        content.addView(button, lp);
    }

    private void toast(String message) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}