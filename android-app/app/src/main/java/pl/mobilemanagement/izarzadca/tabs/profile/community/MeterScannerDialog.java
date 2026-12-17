package pl.mobilemanagement.izarzadca.tabs.profile.community;

import android.app.Dialog;
import android.media.Image;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import pl.mobilemanagement.izarzadca.R;
import pl.mobilemanagement.izarzadca.tabs.profile.community.model.MeterOcr;

/**
 * Real meter scanner: live CameraX preview of the digital water /
 * electricity / gas meter display, on-device ML Kit OCR of the preview
 * frames, and a candidate that must repeat across frames before it can be
 * used. The recognised value is only a proposal - the caller opens the
 * existing reading form with it so the user confirms or edits it before
 * saving. No demo/simulated preview and no fake recognised value.
 */
public class MeterScannerDialog extends DialogFragment {

    public interface Callback {
        void onReadingRecognized(String reading);

        void onEnterManually();
    }

    private static final String ARG_UNIT = "unit";
    private static final String ARG_PREVIOUS = "previous";
    private static final String ARG_AVERAGE = "average";
    private static final long ANALYZE_INTERVAL_MS = 600;
    private static final int STABLE_FRAMES = 2;

    private Callback callback;
    private String unit = "";
    private double previous;
    private double average;

    private TextView hintView;
    private TextView candidateView;
    private Button useButton;

    private ProcessCameraProvider cameraProvider;
    private TextRecognizer recognizer;
    private ExecutorService analysisExecutor;
    private volatile boolean analyzing;
    private volatile long lastAnalyzedAt;
    private String lastCandidate;
    private int stableCount;

    public static MeterScannerDialog newInstance(String unit, double previous, double average,
                                                 Callback callback) {
        MeterScannerDialog dialog = new MeterScannerDialog();
        Bundle args = new Bundle();
        args.putString(ARG_UNIT, unit);
        args.putDouble(ARG_PREVIOUS, previous);
        args.putDouble(ARG_AVERAGE, average);
        dialog.setArguments(args);
        dialog.callback = callback;
        return dialog;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle args = getArguments();
        if (args != null) {
            unit = args.getString(ARG_UNIT, "");
            previous = args.getDouble(ARG_PREVIOUS);
            average = args.getDouble(ARG_AVERAGE);
        }
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        analysisExecutor = Executors.newSingleThreadExecutor();
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_meter_scanner, null);
        hintView = view.findViewById(R.id.meter_scanner_hint);
        candidateView = view.findViewById(R.id.meter_scanner_candidate);
        useButton = view.findViewById(R.id.meter_scanner_use);
        hintView.setText(R.string.meters_scan_searching);
        useButton.setOnClickListener(v -> {
            String reading = lastCandidate;
            dismiss();
            if (callback != null && reading != null) {
                callback.onReadingRecognized(reading);
            }
        });
        view.findViewById(R.id.meter_scanner_manual).setOnClickListener(v -> {
            dismiss();
            if (callback != null) {
                callback.onEnterManually();
            }
        });
        view.findViewById(R.id.meter_scanner_cancel).setOnClickListener(v -> dismiss());

        PreviewView previewView = view.findViewById(R.id.meter_preview);
        previewView.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        startCamera(previewView);

        return new AlertDialog.Builder(requireContext())
                .setTitle(R.string.meters_scanner_title)
                .setView(view)
                .create();
    }

    private void startCamera(PreviewView previewView) {
        ListenableFuture<ProcessCameraProvider> future =
                ProcessCameraProvider.getInstance(requireContext());
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();
                analysis.setAnalyzer(analysisExecutor, this::analyzeFrame);
                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA,
                        preview, analysis);
            } catch (Exception e) {
                onCameraUnavailable();
            }
        }, ContextCompat.getMainExecutor(requireContext()));
    }

    @ExperimentalGetImage
    private void analyzeFrame(ImageProxy imageProxy) {
        long now = System.currentTimeMillis();
        if (analyzing || now - lastAnalyzedAt < ANALYZE_INTERVAL_MS) {
            imageProxy.close();
            return;
        }
        Image mediaImage = imageProxy.getImage();
        if (mediaImage == null) {
            imageProxy.close();
            return;
        }
        analyzing = true;
        lastAnalyzedAt = now;
        InputImage image = InputImage.fromMediaImage(mediaImage,
                imageProxy.getImageInfo().getRotationDegrees());
        recognizer.process(image)
                .addOnSuccessListener(text -> onRecognizedText(text.getText()))
                .addOnCompleteListener(task -> {
                    imageProxy.close();
                    analyzing = false;
                });
    }

    private void onRecognizedText(String text) {
        if (!isAdded()) {
            return;
        }
        String candidate = MeterOcr.bestCandidate(text, previous, average);
        if (candidate == null) {
            stableCount = 0;
            return;
        }
        if (candidate.equals(lastCandidate)) {
            stableCount++;
        } else {
            lastCandidate = candidate;
            stableCount = 1;
        }
        candidateView.setText(candidate + " " + unit);
        boolean stable = stableCount >= STABLE_FRAMES;
        useButton.setEnabled(stable);
        hintView.setText(stable
                ? R.string.meters_scan_found
                : R.string.meters_scan_hint);
    }

    private void onCameraUnavailable() {
        if (!isAdded()) {
            return;
        }
        hintView.setText(R.string.meters_camera_unavailable);
        useButton.setEnabled(false);
    }

    @Override
    public void onDestroyView() {
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
            cameraProvider = null;
        }
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        if (analysisExecutor != null) {
            analysisExecutor.shutdown();
        }
        if (recognizer != null) {
            recognizer.close();
        }
        super.onDestroy();
    }
}
