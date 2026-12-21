package pl.mobilemanagement.izarzadca.tabs.orderservice;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.MenuItem;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.viewpager.widget.ViewPager;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Locale;

import pl.mobilemanagement.izarzadca.BuildConfig;
import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.common.BackHandlerInterface;
import pl.mobilemanagement.izarzadca.databinding.OrderServiceTabBinding;
import pl.mobilemanagement.izarzadca.start_screen.register.LocationListener;
import pl.mobilemanagement.izarzadca.tabs.TabFragment;
import pl.mobilemanagement.izarzadca.tabs.orderservice.model.OrderSummary;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.BaseView;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.OrderSummaryActivity;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.company.view.impl.ChoiceCompanyView;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.photo.AttachPhotoView;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.place.ServicePlaceView;
import pl.mobilemanagement.izarzadca.tabs.orderservice.pages.place.model.Place;
import rx.functions.Action0;

public class OrderServiceTabFragment extends TabFragment implements PageViewListener, BackHandlerInterface, ViewPager.OnPageChangeListener, View.OnClickListener {
    public static final String BUILDER_OBJECT = "BUILDER_OBJECT";
    private static final String PHOTO_FILE_PATH = "PHOTO_FILE_PATH";
    private static final String PENDING_PHOTO_POS = "PENDING_PHOTO_POS";
    private static final String ORDER_SUBMITTED_PENDING_CLEAR = "ORDER_SUBMITTED_PENDING_CLEAR";

    private OrderPagesPagerAdapter adapter;

    private OrderBuilder orderBuilder;

    private int currentPosition = 0;

    private OrderServiceTabBinding binding;

    public String photoFilePath;

    /** Photo slot (1..3) awaiting a camera/gallery result; survives rotation/process death. */
    public int pendingPhotoPos = 0;

    /** Order was submitted and summary is showing; clear only when summary is dismissed. */
    private boolean orderSubmittedPendingClear = false;

    private final ActivityResultLauncher<Intent> cameraLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && photoFilePath != null) {
                    deliverPhoto(photoFilePath);
                }
                photoFilePath = null;
                pendingPhotoPos = 0;
            }
    );

    private final ActivityResultLauncher<Intent> pickLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK) {
                    Intent data = result.getData();
                    Uri selectedImage = data != null ? data.getData() : null;
                    if (selectedImage != null) {
                        deliverPhoto(selectedImage.toString());
                    }
                }
                pendingPhotoPos = 0;
            }
    );

    private Action0 onSuccess;

    private final ActivityResultLauncher<String[]> locationPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            result -> {
                boolean allGranted = true;
                for (boolean r : result.values()) {
                    if (!r) {
                        allGranted = false;
                        break;
                    }
                }
                if (allGranted && onSuccess != null) {
                    onSuccess.call();
                }
            }
    );

    /**
     * Store a camera/gallery result in the order builder even if the photo
     * page view was recreated (rotation/process death) or is not current:
     * the builder is the source of truth, the view only renders it.
     */
    private void deliverPhoto(String uriPath) {
        if (uriPath == null || uriPath.isEmpty()) return;
        createOrderBuilderIfNotExist();
        int pos = pendingPhotoPos;
        if (pos < 1 || pos > 3) {
            // Pending slot lost (e.g. state not restored): use first free slot.
            PhotosBag photos = orderBuilder.getPhotos();
            pos = photos.firstPhoto == null ? 1 : photos.secondPhoto == null ? 2 : photos.thirdPhoto == null ? 3 : 0;
            if (pos == 0) return;
        }
        orderBuilder.getPhotos().setPhoto(pos, uriPath);
        if (adapter != null && adapter.getCurrentPage() instanceof AttachPhotoView) {
            AttachPhotoView targetUI = (AttachPhotoView) adapter.getCurrentPage();
            targetUI.loadPhoto(uriPath, targetUI, orderBuilder, pos);
        }
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        binding = OrderServiceTabBinding.bind(view);
        initOrderBuilder(savedInstanceState);
        if (savedInstanceState != null) {
            photoFilePath = savedInstanceState.getString(PHOTO_FILE_PATH);
            pendingPhotoPos = savedInstanceState.getInt(PENDING_PHOTO_POS, 0);
            orderSubmittedPendingClear = savedInstanceState.getBoolean(ORDER_SUBMITTED_PENDING_CLEAR, false);
        }

        LocationListener locationListener = onSuccess -> {
            OrderServiceTabFragment.this.onSuccess = onSuccess;
            locationPermissionLauncher.launch(new String[] { Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION });
        };

        adapter = new OrderPagesPagerAdapter(
            getContext(),
            newTitle -> binding.subtitleOrder.setText(newTitle),
            newText -> binding.next.setText(newText),
            this,
            getActivity(),
            locationListener
        );

        binding.orderViewPager.setAdapter(adapter);
        setHasOptionsMenu(true);
        setActionBarVisibility(currentPosition > 0);
        updateProgressHeader(0);

        binding.orderViewPager.addOnPageChangeListener(this);
        binding.next.setOnClickListener(this);
    }

    public void dispatchTakePictureIntent() {
        Intent takePictureIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        try {
            File photoFile = createImageFile();
            photoFilePath = photoFile.getAbsolutePath();
            Uri photoURI = FileProvider.getUriForFile(
                requireContext(),
                BuildConfig.APPLICATION_ID + ".provider",
                photoFile
            );
            takePictureIntent.putExtra(MediaStore.EXTRA_OUTPUT, photoURI);
            cameraLauncher.launch(takePictureIntent);
        } catch (IOException ignored) {

        }
    }

    private File createImageFile() throws IOException {
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis());
        return new File(requireContext().getCacheDir(), timeStamp + ".jpg");
    }

    public void dispatchChooseFromGalleryIntent() {
        Intent chooseGalleryIntent = new Intent(Intent.ACTION_PICK, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        pickLauncher.launch(chooseGalleryIntent);
    }

    @Override
    public void onClick(View v) {
        if (adapter != null) adapter.onNext();
    }

    public void setAddress(Place place) {
        if (adapter != null && adapter.getCurrentPage() instanceof ServicePlaceView)
            ((ServicePlaceView) adapter.getCurrentPage()).setAddress(place);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (adapter != null) adapter.onDestroy();
        setActionBarVisibility(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        // Summary dismissed (back / My orders / new order): the submitted
        // order's data was preserved until now, clear it for the next order.
        if (orderSubmittedPendingClear && binding != null && adapter != null) {
            orderSubmittedPendingClear = false;
            orderBuilder = new OrderBuilder();
            binding.orderViewPager.setCurrentItem(0, false);
            updateProgressHeader(0);
            if (adapter.getCurrentPage() != null) {
                binding.subtitleOrder.setText(adapter.getCurrentPage().getTitle());
            }
        }
    }

    private void initOrderBuilder(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null && savedInstanceState.getSerializable(BUILDER_OBJECT) != null) {
            orderBuilder = (OrderBuilder) savedInstanceState.getSerializable(BUILDER_OBJECT);
        } else {
            createOrderBuilderIfNotExist();
        }
    }

    private void createOrderBuilderIfNotExist() {
        if (orderBuilder == null) {
            orderBuilder = new OrderBuilder();
        }
    }

    @Override
    public int getIconResource() {
        return R.drawable.ico_tab_order;
    }

    @Override
    public int getTitleResource() {
        return R.string.tabs_order_service;
    }

    @Override
    protected int getLayout() {
        return R.layout.order_service_tab;
    }

    @Override
    public void showNextPage() {
        final int currentItemPos = binding.orderViewPager.getCurrentItem();
        currentPosition = currentItemPos + 1;
        binding.orderViewPager.setCurrentItem(currentPosition, false);
        updateProgressHeader(currentPosition);
    }


    private void updateProgressHeader(int position) {
        if (binding == null || adapter == null) return;
        final int total = adapter.getCount();
        final int step = Math.max(1, Math.min(total, position + 1));
        final int percent = Math.round(step * 100f / total);
        binding.titleOrder.setText(getString(R.string.step_x_of_y, step, total));
        binding.orderProgressPercent.setText(percent + "%");
        binding.orderProgressBar.setMax(100);
        binding.orderProgressBar.setProgress(percent);
    }

    private void setActionBarVisibility(boolean visible) {
        ActionBar actionBar = ((AppCompatActivity) requireActivity()).getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(visible);
        }
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            onBackPressed();
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public OrderServiceTabFragment getCurrentFragment() {
        return this;
    }

    public boolean onBackPressed() {
        final int currentItemPos = binding.orderViewPager.getCurrentItem();
        if (currentItemPos == 0) {
            return false;
        } else {
            binding.orderViewPager.setCurrentItem(currentItemPos - 1, false);
            updateProgressHeader(binding.orderViewPager.getCurrentItem());
            return true;
        }
    }

    public BaseView getCurrentPage() {
        return adapter.getCurrentPage();
    }

    @Override
    public void finishOrder(OrderSummary orderSummary) {
        // Do NOT clear/reset here: the summary screen is next and the order
        // data must survive until it is dismissed (see onResume). Clearing
        // before the summary lost the order on back/process death.
        orderSubmittedPendingClear = true;
        if (getActivity() != null && orderSummary != null) {
            OrderSummaryActivity.startForResult(getActivity(), orderSummary);
        }
    }

    @Override
    public OrderBuilder getOrderBuilder() {
        createOrderBuilderIfNotExist();
        return orderBuilder;
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        outState.putSerializable(BUILDER_OBJECT, orderBuilder);
        outState.putString(PHOTO_FILE_PATH, photoFilePath);
        outState.putInt(PENDING_PHOTO_POS, pendingPhotoPos);
        outState.putBoolean(ORDER_SUBMITTED_PENDING_CLEAR, orderSubmittedPendingClear);
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {}

    @Override
    public void onPageSelected(int position) {
        updateProgressHeader(position);
        if (adapter.getCurrentPage() instanceof ChoiceCompanyView)
            binding.next.setText(R.string.order_service_choose_companies);
        else
            binding.next.setText(R.string.order_service_btn_next);
        setActionBarVisibility(position > 0);
    }

    @Override
    public void onPageScrollStateChanged(int state) {}
}
