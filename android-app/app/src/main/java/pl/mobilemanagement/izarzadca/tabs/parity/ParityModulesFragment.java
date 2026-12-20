package pl.mobilemanagement.izarzadca.tabs.parity;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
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

import pl.mobilemanagement.izarzadca.R;

/**
 * Android counterparts for the iOS Voting, Guests and Booking prototypes.
 * Deliberately uses local demo content only until matching WebService contracts exist.
 */
public class ParityModulesFragment extends Fragment {
    private LinearLayout content;
    private TabLayout tabs;
    private int selectedTab = 0;

    private String tr(String pl, String en) {
        return "pl".equals(Locale.getDefault().getLanguage()) ? pl : en;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull android.view.LayoutInflater inflater,
                             @Nullable android.view.ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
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

        tabs = new TabLayout(requireContext());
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
        renderSelected();
        return root;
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
                () -> toast(tr("Podgląd: głos nie został wysłany ani zapisany.", "Preview only: vote was not submitted or saved.")));
        card(tr("Wyniki poprzedniego głosowania", "Previous poll results"),
                tr("Przykładowe wyniki • integracja z API do wykonania", "Sample results • API integration pending"));
    }

    private void renderGuests() {
        heading(tr("Goście i paczki", "Guests and parcels"));
        card(tr("Zaproszenia", "Invitations"),
                tr("Maria Silva • dziś, 18:00–22:00 • QR aktywny", "Maria Silva • today, 6–10 PM • QR active"));
        card(tr("Paczki", "Parcels"),
                tr("Mercado Libre • oczekuje na odbiór\nAmazon • odebrana", "Mercado Libre • awaiting pickup\nAmazon • collected"));
        heading(tr("Nowe zaproszenie", "New invitation"));
        field(tr("Imię i nazwisko gościa", "Guest full name"));
        field(tr("Data i godzina wizyty", "Visit date and time"));
        field(tr("Typ wizyty: gość / dostawa / serwis", "Visit type: guest / delivery / service"));
        action(tr("Utwórz zaproszenie (podgląd)", "Create invitation (preview)"),
                () -> toast(tr("Podgląd: zaproszenie i kod QR wymagają integracji z backendem.", "Preview only: invitation and QR code require backend integration.")));
    }

    private void renderBooking() {
        heading(tr("Rezerwacje obiektów", "Facility bookings"));
        card(tr("Basen", "Swimming pool"),
                tr("Przykładowe godziny: 09:00, 10:00, 11:00, 16:00", "Sample slots: 9 AM, 10 AM, 11 AM, 4 PM"));
        card(tr("Siłownia", "Gym"),
                tr("Przykładowe godziny: 07:00, 08:00, 17:00, 18:00", "Sample slots: 7 AM, 8 AM, 5 PM, 6 PM"));
        heading(tr("Nowa rezerwacja", "New booking"));
        field(tr("Data rezerwacji", "Booking date"));
        field(tr("Godzina", "Time"));
        field(tr("Obiekt: basen / siłownia", "Facility: pool / gym"));
        action(tr("Zarezerwuj (podgląd)", "Book (preview)"),
                () -> toast(tr("Podgląd: rezerwacja nie została zapisana.", "Preview only: booking was not saved.")));
        card(tr("Moje rezerwacje", "My bookings"),
                tr("Brak danych z serwera — lista demonstracyjna zostanie podłączona w kolejnym etapie.",
                        "No server data — the demo list will be connected in a later stage."));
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

    private void field(String label) {
        TextView view = new TextView(requireContext());
        view.setText(label);
        view.setTextColor(0xFF4F5D6B);
        view.setTextSize(14);
        view.setPadding(dp(12), dp(13), dp(12), dp(13));
        view.setBackgroundColor(0xFFFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        content.addView(view, lp);
    }

    private void action(String label, Runnable callback) {
        Button button = new Button(requireContext());
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(v -> callback.run());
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
