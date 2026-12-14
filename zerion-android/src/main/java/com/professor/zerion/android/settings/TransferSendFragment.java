package com.professor.zerion.android.settings;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.R;
import com.professor.zerion.android.backup.AccountTransferManager;
import com.professor.zerion.android.backup.AccountTransferManager.Callback;
import com.professor.zerion.android.backup.AccountTransferManager.Status;
import com.professor.zerion.android.backup.TransferException;
import com.professor.zerion.android.contact.add.remote.QrCodeUtils;

import org.zerionproject.core.api.lifecycle.IoExecutor;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import javax.inject.Inject;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import static com.professor.zerion.android.AppModule.getAndroidComponent;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class TransferSendFragment extends Fragment implements Callback {

	@Inject
	@IoExecutor
	Executor ioExecutor;

	@Inject
	AccountTransferManager transferManager;

	private final Handler mainHandler = new Handler(Looper.getMainLooper());
	private final BlockingQueue<String> codeResult = new ArrayBlockingQueue<>(1);

	@Nullable
	private TextView statusText;
	@Nullable
	private ImageView qrImage;
	@Nullable
	private View pairing;
	@Nullable
	private View progress;
	@Nullable
	private ViewGroup steps;
	@Nullable
	private Status lastStatus;
	@Nullable
	private android.app.Dialog codeDialog;
	private boolean started = false;

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		getAndroidComponent(context).inject(this);
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.fragment_transfer_send, container,
				false);
	}

	@Override
	public void onViewCreated(@NonNull View view,
			@Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		requireActivity().getWindow().addFlags(
				android.view.WindowManager.LayoutParams.FLAG_SECURE);
		statusText = view.findViewById(R.id.transfer_status);
		qrImage = view.findViewById(R.id.transfer_qr);
		pairing = view.findViewById(R.id.transfer_pairing);
		progress = view.findViewById(R.id.transfer_progress);
		steps = view.findViewById(R.id.transfer_steps);
		showProgress(lastStatus);
		if (!started) {
			started = true;
			start();
		}
	}

	@Override
	public void onStart() {
		super.onStart();
		requireActivity().setTitle(R.string.transfer_send_title);
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		statusText = null;
		qrImage = null;
		pairing = null;
		progress = null;
		steps = null;
		closeCodeDialog();
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		android.app.Activity activity = getActivity();
		if (activity != null && activity.isChangingConfigurations()) return;
		transferManager.cancel();
		codeResult.offer("");
	}

	private void start() {
		ioExecutor.execute(() -> {
			AccountTransferManager.SendResult result;
			try {
				result = transferManager.send(this);
			} catch (TransferException | RuntimeException e) {
				result = null;
			}
			AccountTransferManager.SendResult r = result;
			mainHandler.post(() -> finishResult(r));
		});
	}

	@Override
	public void onStatus(Status status) {
		mainHandler.post(() -> {
			lastStatus = status;
			setStatus(statusFor(status));
			showProgress(status);
		});
	}

	private void showProgress(@Nullable Status status) {
		if (pairing == null || progress == null || steps == null) return;
		boolean inProgress = !TransferSteps.pairing(status);
		pairing.setVisibility(inProgress ? View.GONE : View.VISIBLE);
		progress.setVisibility(inProgress ? View.VISIBLE : View.GONE);
		TransferSteps.show(steps, TransferSteps.sending(), status);
	}

	@Override
	public void onPairingReady(String qrPayload) {
		mainHandler.post(() -> showQr(qrPayload));
	}

	@Override
	public void onShowConfirmationCode(String code) {
	}

	@Override
	@Nullable
	public String onEnterConfirmationCode() {
		codeResult.clear();
		mainHandler.post(this::showCodeDialog);
		try {
			String r = codeResult.poll(5, TimeUnit.MINUTES);
			return r == null || r.isEmpty() ? null : r;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} finally {
			mainHandler.post(this::closeCodeDialog);
		}
	}

	private void closeCodeDialog() {
		android.app.Dialog dialog = codeDialog;
		codeDialog = null;
		if (dialog != null && dialog.isShowing()) dialog.dismiss();
	}

	private void showQr(String payload) {
		if (!isAdded() || qrImage == null) return;
		Bitmap bmp = QrCodeUtils.generateQrCode(payload);
		if (bmp != null) qrImage.setImageBitmap(bmp);
		setStatus(getString(R.string.transfer_send_show_qr));
	}

	private void showCodeDialog() {
		if (!isAdded()) {
			codeResult.offer("");
			return;
		}
		closeCodeDialog();
		codeDialog = TransferCodeDialog.create(requireContext(),
				new TransferCodeDialog.Listener() {
					@Override
					public void entered(String code) {
						codeResult.offer(code);
					}

					@Override
					public void cancelled() {
						codeResult.offer("");
					}
				});
		codeDialog.show();
	}

	private void finishResult(
			@Nullable AccountTransferManager.SendResult result) {
		if (!isAdded()) return;
		closeCodeDialog();
		if (result == AccountTransferManager.SendResult.MOVED) {
			BackupSuccessDialog.accountMoved(requireContext(), this::signOut)
					.show();
			return;
		}
		boolean sent = result != null;
		new SecureAlertDialogBuilder(requireContext())
				.setTitle(sent ? R.string.transfer_done_title
						: R.string.transfer_failed_title)
				.setMessage(sent ? R.string.transfer_send_done_message
						: R.string.transfer_failed_message)
				.setCancelable(false)
				.setPositiveButton(R.string.ok, (d, w) -> back())
				.show();
	}

	private void signOut() {
		android.app.Activity activity = getActivity();
		if (activity instanceof SettingsActivity) {
			((SettingsActivity) activity).requestProfileSignOut();
		} else if (activity != null) {
			activity.finishAffinity();
		}
	}

	private String statusFor(Status status) {
		switch (status) {
			case PUBLISHING:
				return getString(R.string.transfer_status_publishing);
			case WAITING_FOR_PEER:
				return getString(R.string.transfer_send_show_qr);
			case AUTHENTICATING:
				return getString(R.string.transfer_status_authenticating);
			case TRANSFERRING:
				return getString(R.string.transfer_status_transferring);
			case IMPORTING:
				return getString(R.string.transfer_status_importing);
			case DONE:
				return getString(R.string.transfer_status_done);
			default:
				return getString(R.string.transfer_status_working);
		}
	}

	private void setStatus(String s) {
		if (statusText != null) statusText.setText(s);
	}

	private void back() {
		if (isAdded()) {
			requireActivity().getSupportFragmentManager().popBackStack();
		}
	}
}
