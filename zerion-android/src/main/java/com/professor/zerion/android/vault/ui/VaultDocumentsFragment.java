package com.professor.zerion.android.vault.ui;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.floatingactionbutton.FloatingActionButton;

import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.fragment.BaseFragment;
import com.professor.zerion.android.vault.model.VaultItem;
import com.professor.zerion.android.vault.ui.adapters.VaultDocumentsAdapter;
import com.professor.zerion.android.vault.util.VaultSearch;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;
import javax.inject.Inject;

import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class VaultDocumentsFragment extends BaseFragment {

	@Override
	public void onStop() {
		super.onStop();
		try {
			Activity a = getActivity();
			if (a == null) return;
			java.io.File cacheDir =
					new java.io.File(a.getCacheDir(), "zenc_share");
			if (!cacheDir.exists()) return;
			java.io.File[] children = cacheDir.listFiles();
			if (children == null) return;
			for (java.io.File f : children) {
				try {
					f.delete();
				} catch (Exception ignored) {
				}
			}
		} catch (Exception ignored) {
		}
	}

	private static final int REQUEST_FILE_PICK = 1003;
	private static final int REQUEST_EXPORT_PLAIN = 1004;
	private static final int REQUEST_EXPORT_ZENC = 1006;

	@Nullable
	private VaultItem pendingPlainExport;
	@Nullable
	private VaultItem pendingZencExport;

	@Inject
	ViewModelProvider.Factory viewModelFactory;

	@Inject
	@AppModule.ProfilePrefs
	SharedPreferences profilePrefs;

	private VaultViewModel viewModel;
	private RecyclerView documentsList;
	private LinearLayout emptyState;
	private FloatingActionButton fabAdd;
	private VaultDocumentsAdapter adapter;
	private EditText vaultSearchInput;
	private TextView vaultSortButton;
	private final List<VaultItem> allItems = new ArrayList<>();
	private String searchQuery = "";
	private int sortMode;
	private boolean isPickerMode = false;

	public static VaultDocumentsFragment newInstance() {
		return new VaultDocumentsFragment();
	}

	private static final String ARG_START_ADD = "vt_start_add";

	public static VaultDocumentsFragment adding() {
		VaultDocumentsFragment f = new VaultDocumentsFragment();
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
		View view = inflater.inflate(R.layout.fragment_vault_documents, container, false);

		documentsList = view.findViewById(R.id.documents_list);
		emptyState = view.findViewById(R.id.empty_state);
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

		setupDocumentsList();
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

	private void applyFilterAndSort() {
		List<VaultItem> shown = VaultSearch.filterSort(allItems, searchQuery, sortMode);
		boolean isEmpty = shown.isEmpty();
		emptyState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
		documentsList.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
		if (adapter != null) {
			adapter.setItems(shown);
		}
		vaultSortButton.setText(sortMode == VaultSearch.SORT_RECENT
				? R.string.vault_sort_recent : R.string.vault_sort_name);
	}

	private void setupDocumentsList() {
		documentsList.setLayoutManager(
				new androidx.recyclerview.widget.GridLayoutManager(
						requireContext(), 2));

		adapter = new VaultDocumentsAdapter(new VaultDocumentsAdapter.OnDocumentClickListener() {
			@Override
			public void onDocumentClick(VaultItem item) {
				if (isPickerMode) {
					selectItemForPicker(item);
				} else {
					showSnackbar(getString(R.string.vault_document_opening,
							item.name));
					openDocumentInSecureViewer(item);
				}
			}

			@Override
			public void onDocumentLongClick(VaultItem item) {
				if (!isPickerMode) {
					showDocumentOptions(item);
				}
			}
		});
		documentsList.setAdapter(adapter);
	}

	private void selectItemForPicker(VaultItem item) {
		Activity activity = getActivity();
		if (activity instanceof VaultActivity) {
			((VaultActivity) activity).onItemSelected(item);
		}
	}

	private void openDocumentInSecureViewer(VaultItem item) {
		VaultDocumentViewerFragment viewerFragment = VaultDocumentViewerFragment.newInstance(
				item.id,
				item.name
		);

		if (listener != null) {
			listener.showNextFragment(viewerFragment);
		} else {
			showSnackbar(getString(R.string.vault_document_open_error));
		}
	}

	private void exportDocumentSecurely(VaultItem item) {
		new com.professor.zerion.android.security.SecureAlertDialogBuilder(requireContext())
				.setTitle(R.string.vault_document_export_warning_title)
				.setMessage(R.string.vault_document_export_warning_message)
				.setPositiveButton(R.string.vault_document_export_anyway,
						(dialog, which) -> {
					launchPlainExportPicker(item);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void launchPlainExportPicker(VaultItem item) {
		pendingPlainExport = item;
		Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
		intent.addCategory(Intent.CATEGORY_OPENABLE);
		intent.setType("application/octet-stream");
		intent.putExtra(Intent.EXTRA_TITLE, safeExportName(item.name));
		if (getActivity() instanceof VaultActivity) {
			((VaultActivity) getActivity()).setExpectingChildResult();
		}
		try {
			startActivityForResult(intent, REQUEST_EXPORT_PLAIN);
		} catch (Exception e) {
			pendingPlainExport = null;
			showSnackbar(getString(R.string.vault_no_file_picker));
		}
	}

	private void performDocumentExport(VaultItem item, Uri target) {
		Activity a = getActivity();
		if (a == null) return;
		viewModel.getMediaContent(item.id, new VaultViewModel.MediaContentCallback() {
			@Override
			public void onContentRetrieved(byte[] content) {
				new Thread(() -> {
					try {
						try (java.io.OutputStream out = a.getContentResolver()
								.openOutputStream(target, "wt")) {
							if (out == null) throw new java.io.IOException();
							out.write(content);
							out.flush();
						} finally {
							java.util.Arrays.fill(content, (byte) 0);
						}

						a.runOnUiThread(() -> {
							if (isAdded()) {
								Toast.makeText(a,
										getString(R.string.vault_document_exported),
										Toast.LENGTH_LONG).show();
							}
						});
					} catch (Exception e) {
						a.runOnUiThread(() -> {
							if (isAdded()) {
								Toast.makeText(a,
										getString(R.string.vault_document_export_failed),
										Toast.LENGTH_SHORT).show();
							}
						});
					}
				}).start();
			}

			@Override
			public void onError(String error) {
				if (isAdded()) {
					Toast.makeText(a,
							getString(R.string.vault_document_load_failed, error),
							Toast.LENGTH_SHORT).show();
				}
			}
		});
	}

	private String formatFileSize(long size) {
		if (size <= 0) return "0 B";
		final String[] units = new String[]{"B", "KB", "MB", "GB"};
		int digitGroups = (int) (Math.log10(size) / Math.log10(1024));
		return new java.text.DecimalFormat("#,##0.#").format(size / Math.pow(1024, digitGroups))
				+ " " + units[digitGroups];
	}

	private void showDocumentOptions(VaultItem item) {
		new com.professor.zerion.android.util.ActionSheet(requireContext())
				.title(item.name)
				.action(R.drawable.ic_file_download,
						R.string.vault_doc_export_plain,
						() -> exportDocumentSecurely(item))
				.action(R.drawable.ic_lock, R.string.vault_doc_export_zenc,
						() -> exportAsEncryptedZenc(item))
				.action(R.drawable.ic_share, R.string.vault_doc_share_zenc,
						() -> shareAsEncryptedZenc(item))
				.danger(R.drawable.ic_delete, R.string.delete,
						() -> confirmDeleteDocument(item))
				.show();
	}

	private void exportAsEncryptedZenc(VaultItem item) {
		pendingZencExport = item;
		Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
		intent.addCategory(Intent.CATEGORY_OPENABLE);
		intent.setType("application/octet-stream");
		intent.putExtra(Intent.EXTRA_TITLE,
				neutralExportName(new java.security.SecureRandom()));
		expectChildResult();
		try {
			startActivityForResult(intent, REQUEST_EXPORT_ZENC);
		} catch (Exception e) {
			pendingZencExport = null;
			showSnackbar(getString(R.string.vault_no_file_picker));
		}
	}

	private void askZencPassword(VaultItem item, Uri target) {
		DocumentPasswordDialog dialog = DocumentPasswordDialog.newPasswordDialog(
				getString(R.string.vault_zenc_export_title),
				getString(R.string.vault_zenc_export_message_download)
		);

		dialog.setCallback(new DocumentPasswordDialog.PasswordCallback() {
			@Override
			public void onPasswordEntered(@Nullable char[] password) {
				if (password != null && password.length > 0) {
					performEncryptedExport(item, password, target);
				} else {
					showSnackbar(getString(R.string.vault_zenc_password_required));
				}
			}

			@Override
			public void onPasswordCancelled() {
			}
		});

		dialog.show(getParentFragmentManager(), "export_password");
	}

	static String neutralExportName(java.util.Random random) {
		return String.format(java.util.Locale.US, "export-%08x.zenc",
				random.nextInt());
	}

	private void shareAsEncryptedZenc(VaultItem item) {
		DocumentPasswordDialog dialog = DocumentPasswordDialog.newPasswordDialog(
				getString(R.string.vault_zenc_export_title),
				getString(R.string.vault_zenc_export_message_share)
		);

		dialog.setCallback(new DocumentPasswordDialog.PasswordCallback() {
			@Override
			public void onPasswordEntered(@Nullable char[] password) {
				if (password != null && password.length > 0) {
					performEncryptedExport(item, password, null);
				} else {
					showSnackbar(getString(R.string.vault_zenc_password_required));
				}
			}

			@Override
			public void onPasswordCancelled() {
			}
		});

		dialog.show(getParentFragmentManager(), "share_password");
	}

	private void performEncryptedExport(VaultItem item, char[] password,
			@Nullable Uri target) {
		Activity a = getActivity();
		if (a == null) return;
		viewModel.getMediaContent(item.id, new VaultViewModel.MediaContentCallback() {
			@Override
			public void onContentRetrieved(byte[] content) {
				new Thread(() -> {
					try {
						byte[] zencData = com.professor.zerion.android.vault.utils.EncryptedFileExporter
								.exportEncrypted(item.name, content, password);

						java.util.Arrays.fill(content, (byte) 0);

						if (target == null) {
							shareZencFile(a, neutralExportName(
									new java.security.SecureRandom()),
									zencData);
						} else {
							writeZencTo(a, target, zencData);
						}

					} catch (Exception e) {
						a.runOnUiThread(() -> {
							if (isAdded()) {
								Toast.makeText(a,
										getString(R.string.vault_document_export_generic_failed),
										Toast.LENGTH_SHORT).show();
							}
						});
					}
				}).start();
			}

			@Override
			public void onError(String error) {
				if (isAdded()) {
					Toast.makeText(a,
							getString(R.string.vault_document_load_failed, error),
							Toast.LENGTH_SHORT).show();
				}
			}
		});
	}

	private void shareZencFile(Activity a, String filename, byte[] zencData) {
		try {
			java.io.File cacheDir = new java.io.File(a.getCacheDir(), "zenc_share");
			if (!cacheDir.exists()) {
				cacheDir.mkdirs();
			}
			shredZencShareCache(cacheDir);

			java.io.File zencFile = new java.io.File(cacheDir, filename);
			java.io.FileOutputStream fos = new java.io.FileOutputStream(zencFile);
			fos.write(zencData);
			fos.close();

			java.util.Arrays.fill(zencData, (byte) 0);

			android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
					a,
					a.getPackageName() + ".fileprovider",
					zencFile
			);

			android.content.Intent shareIntent = new android.content.Intent(android.content.Intent.ACTION_SEND);
			shareIntent.setType("application/octet-stream");
			shareIntent.putExtra(android.content.Intent.EXTRA_STREAM, uri);
			shareIntent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);

			a.runOnUiThread(() -> {
				if (isAdded()) {
					expectChildResult();
					startActivity(android.content.Intent.createChooser(shareIntent,
							getString(R.string.vault_zenc_share_chooser)));
					Toast.makeText(a,
							getString(R.string.vault_zenc_sharing_reminder),
							Toast.LENGTH_LONG).show();
				}
			});

		} catch (Exception e) {
			a.runOnUiThread(() -> {
				if (isAdded()) {
					Toast.makeText(a,
							getString(R.string.vault_zenc_share_failed),
							Toast.LENGTH_SHORT).show();
				}
			});
		}
	}

	private void writeZencTo(Activity a, Uri target, byte[] zencData) {
		try {
			try (java.io.OutputStream out = a.getContentResolver()
					.openOutputStream(target, "wt")) {
				if (out == null) throw new java.io.IOException();
				out.write(zencData);
			} finally {
				java.util.Arrays.fill(zencData, (byte) 0);
			}

			a.runOnUiThread(() -> {
				if (isAdded()) {
					Toast.makeText(a, R.string.vault_zenc_saved,
							Toast.LENGTH_LONG).show();
				}
			});

		} catch (Exception e) {
			a.runOnUiThread(() -> {
				if (isAdded()) {
					Toast.makeText(a,
							getString(R.string.vault_zenc_save_failed),
							Toast.LENGTH_SHORT).show();
				}
			});
		}
	}

	private void confirmDeleteDocument(VaultItem item) {
		new com.professor.zerion.android.util.ConfirmSheet(requireContext())
				.icon(R.drawable.ic_delete, true)
				.title(getString(R.string.vault_document_delete_title))
				.message(getString(R.string.vault_document_delete_message))
				.danger(R.string.delete, () -> {
					viewModel.deleteItem(item.id);
					showSnackbar(getString(R.string.vault_document_deleted));
				})
				.secondary(R.string.cancel, null)
				.show();
	}

	private void setupClickListeners() {
		if (isPickerMode) {
			fabAdd.setVisibility(View.GONE);
		} else {
			fabAdd.setOnClickListener(v -> showAddDocumentOptions());
			if (startsWithAdd()) showAddDocumentOptions();
		}
	}

	private void showAddDocumentOptions() {
		new com.professor.zerion.android.util.ActionSheet(requireContext())
				.title(getString(R.string.vault_document_add_action))
				.action(R.drawable.ic_file, R.string.vault_doc_import,
						this::pickDocument)
				.action(R.drawable.ic_text, R.string.vault_doc_new_text,
						this::createNewTextDocument)
				.show();
	}

	private void createNewTextDocument() {
		TextEditorFragment fragment = TextEditorFragment.newInstance();
		if (listener != null) {
			listener.showNextFragment(fragment);
		} else {
			showSnackbar(getString(R.string.vault_editor_open_error));
		}
	}

	private void pickDocument() {
		Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
		intent.setType("*/*");
		intent.addCategory(Intent.CATEGORY_OPENABLE);
		intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
				"application/pdf",
				"application/vnd.openxmlformats-officedocument.wordprocessingml.document",
				"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
				"application/vnd.openxmlformats-officedocument.presentationml.presentation",
				"text/plain"
		});

		expectChildResult();
		startActivityForResult(
				Intent.createChooser(intent,
						getString(R.string.vault_select_document)),
				REQUEST_FILE_PICK
		);
	}

	private void expectChildResult() {
		if (getActivity() instanceof VaultActivity) {
			((VaultActivity) getActivity()).setExpectingChildResult();
		}
	}

	private static void shredZencShareCache(java.io.File cacheDir) {
		java.io.File[] stale = cacheDir.listFiles();
		if (stale == null) return;
		java.security.SecureRandom rng = new java.security.SecureRandom();
		for (java.io.File f : stale) {
			try {
				long len = f.length();
				if (len > 0) {
					byte[] noise = new byte[(int) Math.min(len, 1 << 20)];
					try (java.io.FileOutputStream fos =
							new java.io.FileOutputStream(f, false)) {
						long written = 0;
						while (written < len) {
							int chunk = (int) Math.min(noise.length,
									len - written);
							rng.nextBytes(noise);
							fos.write(noise, 0, chunk);
							written += chunk;
						}
						fos.getFD().sync();
					}
					java.util.Arrays.fill(noise, (byte) 0);
				}
				f.delete();
			} catch (Exception ignored) {
				try { f.delete(); } catch (Exception ignored2) {}
			}
		}
	}

	@Override
	public void onResume() {
		super.onResume();
		try {
			android.content.Context ctx = getContext();
			if (ctx != null) {
				java.io.File cacheDir = new java.io.File(ctx.getCacheDir(),
						"zenc_share");
				if (cacheDir.exists()) shredZencShareCache(cacheDir);
			}
		} catch (Exception ignored) {
		}
	}

	@Override
	public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);

		if (requestCode == REQUEST_EXPORT_ZENC) {
			VaultItem item = pendingZencExport;
			pendingZencExport = null;
			Uri target = data == null ? null : data.getData();
			if (resultCode == Activity.RESULT_OK && item != null
					&& target != null) {
				askZencPassword(item, target);
			}
			return;
		}
		if (requestCode == REQUEST_EXPORT_PLAIN) {
			VaultItem item = pendingPlainExport;
			pendingPlainExport = null;
			Uri target = data == null ? null : data.getData();
			if (resultCode == Activity.RESULT_OK && item != null
					&& target != null) {
				performDocumentExport(item, target);
			}
			return;
		}
		if (resultCode == Activity.RESULT_OK && data != null) {
			if (requestCode == REQUEST_FILE_PICK) {
				Uri fileUri = com.professor.zerion.android.util.PickedUris
						.accept(requireContext(), data.getData());
				if (fileUri != null) {
					String fileName = getFileName(fileUri);

					try {
						java.io.InputStream inputStream = requireContext().getContentResolver()
								.openInputStream(fileUri);
						if (inputStream != null) {
							java.io.ByteArrayOutputStream outputStream = new java.io.ByteArrayOutputStream();
							byte[] buffer = new byte[4096];
							int bytesRead;
							while ((bytesRead = inputStream.read(buffer)) != -1) {
								outputStream.write(buffer, 0, bytesRead);
							}
							inputStream.close();

							byte[] content = outputStream.toByteArray();
							outputStream.close();

							showPasswordDialogForImport(fileName, content,
									requireContext().getContentResolver()
											.getType(fileUri));
						}
					} catch (Exception e) {
						showSnackbar(getString(R.string.vault_document_read_failed));
					}
				}
			}
		}
	}

	private void showPasswordDialogForImport(String fileName, byte[] content,
			@Nullable String mimeType) {
		DocumentPasswordDialog dialog = DocumentPasswordDialog.newPasswordDialog(
				getString(R.string.vault_document_protect_title),
				getString(R.string.vault_document_protect_message_optional)
		);

		dialog.setCallback(new DocumentPasswordDialog.PasswordCallback() {
			@Override
			public void onPasswordEntered(@Nullable char[] password) {
				viewModel.addDocumentWithPassword(fileName, content, mimeType,
						password);
			}

			@Override
			public void onPasswordCancelled() {
				showSnackbar(getString(R.string.vault_import_cancelled));

				java.util.Arrays.fill(content, (byte) 0);
			}
		});

		dialog.show(getParentFragmentManager(), "password_dialog");
	}

	static String safeExportName(String name) {
		return com.professor.zerion.android.untrusted.SafeFileNames.sanitize(name,
				"vault-item");
	}

	private String getFileName(Uri uri) {
		String result = null;
		if ("content".equals(uri.getScheme())) {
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

	private void observeViewModel() {
		viewModel.getVaultItems().observe(getViewLifecycleOwner(), items -> {
			if (items != null) {
				List<VaultItem> docItems = new ArrayList<>();
				for (VaultItem item : items) {
					if (item.type == VaultItem.ItemType.DOCUMENT) {
						docItems.add(item);
					}
				}

				allItems.clear();
				allItems.addAll(docItems);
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
		return "VaultDocumentsFragment";
	}
}