package com.professor.zerion.android.vault.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import androidx.core.content.FileProvider;
import com.professor.zerion.android.vault.utils.SecureMemory;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.vault.model.VaultItem;
import com.professor.zerion.android.vault.ui.adapters.VaultGalleryAdapter;
import com.professor.zerion.android.vault.util.VaultSearch;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class VaultGalleryFragment extends BaseFragment {

	private static final int REQUEST_IMAGE_PICK = 1001;
	@Nullable
	private android.app.Dialog mediaDialog = null;
	private static final int REQUEST_IMAGE_CAPTURE = 1002;
	private static final int REQUEST_CAMERA_PERMISSION = 2001;

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	@Inject
	@AppModule.ProfilePrefs
	SharedPreferences profilePrefs;

	private VaultViewModel viewModel;
	private RecyclerView galleryGrid;
	private View emptyText;
	private FloatingActionButton fabAdd;
	private VaultGalleryAdapter adapter;
	private EditText vaultSearchInput;
	private TextView vaultSortButton;
	private final List<VaultItem> allItems = new ArrayList<>();
	private String searchQuery = "";
	private int sortMode;
	private boolean isPickerMode = false;

	public static VaultGalleryFragment newInstance() {
		return new VaultGalleryFragment();
	}

	private static final String ARG_START_ADD = "vt_start_add";

	public static VaultGalleryFragment adding() {
		VaultGalleryFragment f = new VaultGalleryFragment();
		Bundle args = new Bundle();
		args.putBoolean(ARG_START_ADD, true);
		f.setArguments(args);
		return f;
	}

	private boolean startsWithAdd() {
		Bundle args = getArguments();
		if (args == null || !args.getBoolean(ARG_START_ADD, false)) {
			return false;
		}
		args.remove(ARG_START_ADD);
		return true;
	}

	public void setPickerMode(boolean pickerMode) {
		this.isPickerMode = pickerMode;
	}

	@Override
	public void injectFragment(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	public View onCreateView(LayoutInflater inflater,
			@Nullable ViewGroup container,
			@Nullable Bundle savedInstanceState) {
		View view = inflater.inflate(R.layout.fragment_vault_gallery, container, false);

		galleryGrid = view.findViewById(R.id.gallery_grid);
		emptyText = view.findViewById(R.id.gallery_empty_text);
		fabAdd = view.findViewById(R.id.fab_add);
		vaultSearchInput = view.findViewById(R.id.vault_search_input);
		vaultSortButton = view.findViewById(R.id.vault_sort_button);

		return view;
	}

	@Override
	public void onViewCreated(View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		viewModel = new ViewModelProvider(requireActivity(), viewModelFactory)
				.get(VaultViewModel.class);

		sortMode = profilePrefs.getInt("vault_sort_mode", VaultSearch.SORT_NAME);

		setupGalleryGrid();
		setupMediaTabs(view);
		setupSearchAndSort();
		setupClickListeners();
		observeViewModel();
	}

	private void setupSearchAndSort() {
		vaultSearchInput.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				searchQuery = s.toString();
				applyFilterAndSort();
			}
		});

		vaultSortButton.setOnClickListener(v -> {
			sortMode = sortMode == VaultSearch.SORT_NAME
					? VaultSearch.SORT_RECENT : VaultSearch.SORT_NAME;
			profilePrefs.edit().putInt("vault_sort_mode", sortMode).apply();
			applyFilterAndSort();
		});
	}

	private int mediaFilter =
			com.professor.zerion.android.vault.util.MediaFilter.ALL;
	private com.google.android.material.button.MaterialButton[] mediaTabs;
	private TextView mediaCount;

	private void setupMediaTabs(View view) {
		mediaCount = view.findViewById(R.id.vt_gallery_count);
		mediaTabs = new com.google.android.material.button.MaterialButton[] {
				view.findViewById(R.id.vt_gallery_all),
				view.findViewById(R.id.vt_gallery_photos),
				view.findViewById(R.id.vt_gallery_videos)};
		for (int i = 0; i < mediaTabs.length; i++) {
			final int filter = i;
			mediaTabs[i].setOnClickListener(v -> {
				mediaFilter = filter;
				applyFilterAndSort();
			});
		}
	}

	private void applyFilterAndSort() {
		List<VaultItem> shown = VaultSearch.filterSort(
				com.professor.zerion.android.vault.util.MediaFilter.apply(
						allItems, mediaFilter), searchQuery, sortMode);
		if (mediaTabs != null) {
			for (int i = 0; i < mediaTabs.length; i++) {
				mediaTabs[i].setChecked(i == mediaFilter);
			}
			mediaCount.setText(getResources().getQuantityString(
					R.plurals.vt_item_count, shown.size(), shown.size()));
		}
		boolean isEmpty = shown.isEmpty();
		emptyText.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
		galleryGrid.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
		if (adapter != null) {
			adapter.setItems(shown);
		}
		vaultSortButton.setText(sortMode == VaultSearch.SORT_RECENT
				? R.string.vault_sort_recent : R.string.vault_sort_name);
	}

	private void setupGalleryGrid() {
		galleryGrid.setLayoutManager(new GridLayoutManager(requireContext(), 3));

		adapter = new VaultGalleryAdapter(viewModel, new VaultGalleryAdapter.OnImageClickListener() {
			@Override
			public void onImageClick(VaultItem item) {
				if (isPickerMode) {
					selectItemForPicker(item);
				} else {
					openMediaViewer(item);
				}
			}

			@Override
			public void onImageLongClick(VaultItem item) {
				if (!isPickerMode) {
					showItemOptions(item);
				}
			}
		});
		galleryGrid.setAdapter(adapter);
	}

	private void setupClickListeners() {
		if (isPickerMode) {
			fabAdd.setVisibility(View.GONE);
		} else {
			fabAdd.setOnClickListener(v -> showAddImageDialog());
			if (startsWithAdd()) showAddImageDialog();
		}
	}

	private void selectItemForPicker(VaultItem item) {
		Activity activity = getActivity();
		if (activity instanceof VaultActivity) {
			((VaultActivity) activity).onItemSelected(item);
		}
	}

	private void openMediaViewer(VaultItem item) {
		if (item == null || item.id == null) {
			showSnackbar(getString(R.string.vault_gallery_load_invalid));
			return;
		}

		Activity openActivity = requireActivity();
		dismissMediaDialog();
		android.app.Dialog dialog = com.professor.zerion.android.security
				.SecureDialogs.protectSecret(new android.app.Dialog(openActivity,
						android.R.style.Theme_Black_NoTitleBar_Fullscreen));
		mediaDialog = dialog;

		View dialogView = LayoutInflater.from(openActivity)
				.inflate(R.layout.dialog_media_viewer, null);

		ImageView imageView = dialogView.findViewById(R.id.media_image);
		ImageView closeButton = dialogView.findViewById(R.id.close_button);
		TextView titleText = dialogView.findViewById(R.id.media_title);

		if (titleText != null) {
			titleText.setText(item.name != null ? item.name
					: getString(R.string.media));
		}

		if (imageView != null) {
			imageView.setImageResource(R.drawable.ic_photo);
		}

		if (closeButton != null) {
			closeButton.setOnClickListener(v -> dialog.dismiss());
		}

		dialog.setContentView(dialogView);
		dialog.show();

		final android.graphics.Bitmap[] bitmapHolder = new android.graphics.Bitmap[1];
		dialog.setOnDismissListener(d -> {
			if (mediaDialog == dialog) mediaDialog = null;
			if (bitmapHolder[0] != null && !bitmapHolder[0].isRecycled()) {
				bitmapHolder[0].recycle();
				bitmapHolder[0] = null;
			}
		});

		viewModel.getMediaContent(item.id, new VaultViewModel.MediaContentCallback() {
			@Override
			public void onContentRetrieved(byte[] content) {
				new Thread(() -> {
					android.graphics.Bitmap bitmap = com.professor.zerion.android.untrusted
							.SafeImageDecoder.decode(content,
									com.professor.zerion.android.untrusted
											.SafeImageDecoder.MAX_DIMENSION);

					if (bitmap == null) {
						Activity a = getActivity();
						if (a != null) {
							a.runOnUiThread(() -> {
								if (isAdded()) {
									Toast.makeText(a,
											getString(R.string.vault_gallery_decode_failed),
											Toast.LENGTH_SHORT).show();
								}
								dialog.dismiss();
							});
						}
						java.util.Arrays.fill(content, (byte) 0);
						return;
					}

					bitmapHolder[0] = bitmap;
					Activity a = getActivity();
					if (a != null) {
						a.runOnUiThread(() -> {
							if (!viewModel.isVaultUnlocked()
									|| !dialog.isShowing()) {
								dialog.dismiss();
								if (!bitmap.isRecycled()) bitmap.recycle();
								return;
							}
							if (imageView != null) {
								imageView.setImageBitmap(bitmap);
							}
						});
					}

					java.util.Arrays.fill(content, (byte) 0);
				}).start();
			}

			@Override
			public void onError(String error) {
				if (isAdded()) {
					Toast.makeText(openActivity,
							getString(R.string.vault_gallery_load_failed, error),
							Toast.LENGTH_SHORT).show();
				}
				dialog.dismiss();
			}
		});
	}

	private void showItemOptions(VaultItem item) {
		new com.professor.zerion.android.util.ActionSheet(requireContext())
				.title(item.name)
				.action(R.drawable.ic_image, R.string.vault_action_view,
						() -> openMediaViewer(item))
				.danger(R.drawable.ic_delete, R.string.delete,
						() -> confirmDelete(item))
				.show();
	}

	private void confirmDelete(VaultItem item) {
		new com.professor.zerion.android.util.ConfirmSheet(requireContext())
				.icon(R.drawable.ic_delete, true)
				.title(getString(R.string.vault_delete_confirm))
				.message(getString(R.string.vault_delete_confirm_message))
				.danger(R.string.delete, () -> {
					viewModel.deleteItem(item.id);
					showSnackbar(getString(R.string.vault_gallery_deleted,
							item.name));
				})
				.secondary(R.string.cancel, null)
				.show();
	}

	private void showAddImageDialog() {
		new com.professor.zerion.android.util.ActionSheet(requireContext())
				.title(getString(R.string.vault_add_image))
				.action(R.drawable.ic_camera_24dp, R.string.take_photo,
						this::checkCameraPermissionAndCapture)
				.action(R.drawable.ic_image,
						R.string.vault_choose_from_gallery,
						this::pickImageFromGallery)
				.show();
	}

	private void checkCameraPermissionAndCapture() {
		if (ContextCompat.checkSelfPermission(requireContext(),
				Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
			captureImage();
		} else {
			ActivityCompat.requestPermissions(requireActivity(),
					new String[]{Manifest.permission.CAMERA},
					REQUEST_CAMERA_PERMISSION);
		}
	}

	private void expectChildResult() {
		if (getActivity() instanceof VaultActivity) {
			((VaultActivity) getActivity()).setExpectingChildResult();
		}
	}

	private void captureImage() {
		Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
		if (intent.resolveActivity(requireActivity().getPackageManager()) != null) {
			try {
				java.io.File dir = new java.io.File(
						requireContext().getCacheDir(), "camera_photos");
				if (!dir.exists() && !dir.mkdirs()) return;
				java.io.File photo = new java.io.File(dir,
						com.professor.zerion.android.util.CameraFileNames.random("capture_", ".jpg"));
				pendingCaptureFile = photo;
				Uri uri = FileProvider.getUriForFile(requireContext(),
						requireContext().getPackageName() + ".fileprovider",
						photo);
				intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
				intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
			} catch (RuntimeException e) {
				pendingCaptureFile = null;
			}
			expectChildResult();
			startActivityForResult(intent, REQUEST_IMAGE_CAPTURE);
		}
	}

	@Nullable
	private java.io.File pendingCaptureFile;

	@Nullable
	private byte[] readFileFully(java.io.File f) {
		try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
			long len = f.length();
			if (len <= 0 || len > 64L * 1024L * 1024L) return null;
			byte[] out = new byte[(int) len];
			int read = 0;
			while (read < out.length) {
				int n = in.read(out, read, out.length - read);
				if (n < 0) return null;
				read += n;
			}
			return out;
		} catch (java.io.IOException e) {
			return null;
		}
	}

	private void pickImageFromGallery() {
		Intent intent = new Intent(Intent.ACTION_PICK,
				MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
		expectChildResult();
		startActivityForResult(intent, REQUEST_IMAGE_PICK);
	}

	@Override
	public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);

		if (requestCode == REQUEST_IMAGE_CAPTURE) {
			java.io.File photo = pendingCaptureFile;
			pendingCaptureFile = null;
			if (resultCode == Activity.RESULT_OK && photo != null
					&& photo.exists() && photo.length() > 0) {
				try {
					byte[] content = readFileFully(photo);
					if (content != null && content.length > 0) {
						String fileName =
								"photo_" + System.currentTimeMillis() + ".jpg";
						viewModel.addMediaToVault(VaultItem.ItemType.IMAGE,
								fileName, content, "image/jpeg");
					}
				} finally {
					SecureMemory.secureDeleteFile(photo, 0L, false);
				}
			} else if (photo != null) {
				SecureMemory.secureDeleteFile(photo, 0L, false);
			}
			return;
		}

		if (resultCode == Activity.RESULT_OK && data != null) {
			if (requestCode == REQUEST_IMAGE_PICK) {
				Uri imageUri = com.professor.zerion.android.util.PickedUris
						.accept(requireContext(), data.getData());
				if (imageUri != null) {
					java.io.InputStream inputStream = null;
					try {
						inputStream = requireContext().getContentResolver()
								.openInputStream(imageUri);
						if (inputStream != null) {
							java.io.ByteArrayOutputStream outputStream = new java.io.ByteArrayOutputStream();
							byte[] buffer = new byte[4096];
							int bytesRead;
							long totalRead = 0;
							while ((bytesRead = inputStream.read(buffer)) != -1) {
								totalRead += bytesRead;
								if (totalRead > 20 * 1024 * 1024) {
									throw new java.io.IOException("Image too large");
								}
								outputStream.write(buffer, 0, bytesRead);
							}

							byte[] content = outputStream.toByteArray();
							outputStream.close();

							String fileName = getFileName(imageUri);
							if (fileName == null) {
								fileName = "image_" + System.currentTimeMillis() + ".jpg";
							}

							viewModel.addMediaToVault(VaultItem.ItemType.IMAGE, fileName, content, "image/jpeg");
						}
					} catch (Exception e) {
						showSnackbar(getString(R.string.vault_gallery_image_save_failed));
					} finally {
						if (inputStream != null) {
							try {
								inputStream.close();
							} catch (Exception e) {
							}
						}
					}
				}
			}
		}
	}

	private String getFileName(Uri uri) {
		String result = null;
		if (uri.getScheme() != null && uri.getScheme().equals("content")) {
			android.database.Cursor cursor = requireContext().getContentResolver()
					.query(uri, null, null, null, null);
			try {
				if (cursor != null && cursor.moveToFirst()) {
					int index = cursor.getColumnIndex(
							android.provider.OpenableColumns.DISPLAY_NAME);
					if (index >= 0) {
						result = cursor.getString(index);
					}
				}
			} finally {
				if (cursor != null) cursor.close();
			}
		}
		if (result == null) {
			result = uri.getPath();
			if (result == null) return "";
			int cut = result.lastIndexOf('/');
			if (cut != -1) {
				result = result.substring(cut + 1);
			}
		}
		return result;
	}

	@Override
	public void onRequestPermissionsResult(int requestCode,
			String[] permissions,
			int[] grantResults) {
		if (requestCode == REQUEST_CAMERA_PERMISSION) {
			if (grantResults.length > 0 &&
					grantResults[0] == PackageManager.PERMISSION_GRANTED) {
				captureImage();
			} else {
				showSnackbar(getString(R.string.vault_gallery_camera_permission));
			}
		}
	}

	void dismissMediaDialog() {
		android.app.Dialog d = mediaDialog;
		mediaDialog = null;
		if (d != null && d.isShowing()) d.dismiss();
	}

	@Nullable
	android.app.Dialog mediaDialog() {
		return mediaDialog;
	}

	@Override
	public void onDestroyView() {
		dismissMediaDialog();
		super.onDestroyView();
	}

	private void observeViewModel() {
		viewModel.getVaultState().observe(getViewLifecycleOwner(), state -> {
			if (state != VaultViewModel.VaultState.UNLOCKED) {
				dismissMediaDialog();
			}
		});
		viewModel.getVaultItems().observe(getViewLifecycleOwner(), items -> {
			if (items != null) {
				List<VaultItem> mediaItems = new ArrayList<>();
				for (VaultItem item : items) {
					if (item.type == VaultItem.ItemType.IMAGE ||
							item.type == VaultItem.ItemType.VIDEO) {
						mediaItems.add(item);
					}
				}

				allItems.clear();
				allItems.addAll(mediaItems);
				applyFilterAndSort();
			}
		});
		viewModel.getSuccessMessage().observe(getViewLifecycleOwner(), m -> {
			if (m != null && !m.isEmpty()) {
				showSnackbar(m);
				viewModel.clearMessages();
			}
		});
		viewModel.getErrorMessage().observe(getViewLifecycleOwner(), m -> {
			if (m != null && !m.isEmpty()) {
				showSnackbar(m);
				viewModel.clearMessages();
			}
		});

		viewModel.loadVaultItems();
	}

	private void showSnackbar(CharSequence message) {
		View v = getView();
		if (v != null) {
			new com.professor.zerion.android.util.ZerionSnackbarBuilder()
					.make(v, message,
							com.google.android.material.snackbar.Snackbar
									.LENGTH_SHORT)
					.show();
		} else if (getContext() != null) {
			Toast.makeText(requireContext(), message,
					Toast.LENGTH_SHORT).show();
		}
	}

	@Override
	public String getUniqueTag() {
		return "VaultGalleryFragment";
	}
}