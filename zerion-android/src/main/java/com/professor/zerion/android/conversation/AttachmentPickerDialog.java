package com.professor.zerion.android.conversation;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class AttachmentPickerDialog extends BottomSheetDialogFragment {

	public interface AttachmentPickerListener {
		void onCameraSelected();
		void onVideoSelected();
		void onPhoneGallerySelected();
		void onVaultGallerySelected();
		void onPhoneDocumentsSelected();
		void onVaultDocumentsSelected();
		void onStickersSelected();
	}

	private AttachmentPickerListener listener;

	private static final String ARG_MESH = "meshMode";

	public static AttachmentPickerDialog newInstance() {
		return newInstance(false);
	}

	public static AttachmentPickerDialog newInstance(boolean meshMode) {
		AttachmentPickerDialog d = new AttachmentPickerDialog();
		Bundle args = new Bundle();
		args.putBoolean(ARG_MESH, meshMode);
		d.setArguments(args);
		return d;
	}

	@Override
	public void onAttach(@NonNull Context context) {
		super.onAttach(context);
		if (context instanceof AttachmentPickerListener) {
			listener = (AttachmentPickerListener) context;
		} else {
			throw new RuntimeException(context.toString()
					+ " must implement AttachmentPickerListener");
		}
	}

	@NonNull
	@Override
	public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
		BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);

		View view = LayoutInflater.from(getContext())
				.inflate(R.layout.dialog_attachment_picker, null);
		dialog.setContentView(view);
		dialog.getBehavior().setSkipCollapsed(true);
		dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);

		View camera = view.findViewById(R.id.attachment_camera);
		camera.setOnClickListener(v -> {
			if (listener != null) {
				listener.onCameraSelected();
			}
			dismiss();
		});

		View video = view.findViewById(R.id.attachment_video);
		boolean meshMode = getArguments() != null
				&& getArguments().getBoolean(ARG_MESH);
		if (meshMode) video.setVisibility(View.GONE);
		video.setOnClickListener(v -> {
			if (listener != null) {
				listener.onVideoSelected();
			}
			dismiss();
		});

		View stickers = view.findViewById(R.id.attachment_stickers);
		stickers.setOnClickListener(v -> {
			if (listener != null) {
				listener.onStickersSelected();
			}
			dismiss();
		});

		View phoneGallery = view.findViewById(R.id.attachment_phone_gallery);
		phoneGallery.setOnClickListener(v -> {
			if (listener != null) {
				listener.onPhoneGallerySelected();
			}
			dismiss();
		});

		View vaultGallery = view.findViewById(R.id.attachment_vault_gallery);
		vaultGallery.setOnClickListener(v -> {
			if (listener != null) {
				listener.onVaultGallerySelected();
			}
			dismiss();
		});

		View phoneDocuments = view.findViewById(R.id.attachment_phone_documents);
		phoneDocuments.setOnClickListener(v -> {
			if (listener != null) {
				listener.onPhoneDocumentsSelected();
			}
			dismiss();
		});

		View vaultDocuments = view.findViewById(R.id.attachment_vault_documents);
		vaultDocuments.setOnClickListener(v -> {
			if (listener != null) {
				listener.onVaultDocumentsSelected();
			}
			dismiss();
		});

		return dialog;
	}

	@Override
	public void onDetach() {
		super.onDetach();
		listener = null;
	}
}
