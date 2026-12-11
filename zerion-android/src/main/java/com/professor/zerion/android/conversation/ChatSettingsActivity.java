package com.professor.zerion.android.conversation;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.switchmaterial.SwitchMaterial;
import com.professor.zerion.R;
import com.professor.zerion.android.AppModule;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;

import org.zerionproject.core.api.connection.ConnectionRegistry;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.app.api.identity.AuthorInfo;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.inject.Inject;

import static com.professor.zerion.android.conversation.ConversationActivity.CONTACT_ID;
import static com.professor.zerion.android.view.AuthorView.setAvatar;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class ChatSettingsActivity extends ZerionActivity {

	private static final String PREF_MUTE_PREFIX = "mute_";
	private static final String PREF_VIBRATION_PREFIX = "vibration_";
	private static final String PREF_TIMER_PREFIX = "timer_";

	public static final String EXTRA_CAN_CALL = "zerion.CAN_CALL";
	public static final String EXTRA_CAN_INTRODUCE = "zerion.CAN_INTRODUCE";
	public static final String EXTRA_FROM_CHAT = "zerion.FROM_CHAT";
	public static final String EXTRA_ACTION = "zerion.CONTACT_ACTION";
	public static final int ACTION_CALL = 1;
	public static final int ACTION_INTRODUCE = 2;
	public static final int ACTION_CLEAR_CHAT = 3;
	public static final int ACTION_DELETE_CONTACT = 4;

	@Inject
	ViewModelProvider.Factory viewModelFactory;
	@Inject
	ConnectionRegistry connectionRegistry;

	private ConversationViewModel viewModel;
	private ContactConnectionViewModel connectionViewModel;
	private ContactId contactId;
	private SharedPreferences prefs;

	private ImageView contactAvatar;
	private TextView contactName;
	private TextView contactStatus;
	private View contactPresence;
	private View verifiedPill;
	private TextView nicknameValue;
	private View safetyNumberState;
	private SwitchMaterial muteNotificationsSwitch;
	private SwitchMaterial vibrationSwitch;
	private TextView securityLevelTitle;
	private TextView securityLevelDescription;
	private TextView disappearingMessagesValue;
	private View keysOutOfSyncCard;
	private TextView keysOutOfSyncTitle;
	private TextView keysOutOfSyncMessage;

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
		viewModel = new ViewModelProvider(this, viewModelFactory)
				.get(ConversationViewModel.class);
		connectionViewModel = new ViewModelProvider(this, viewModelFactory)
				.get(ContactConnectionViewModel.class);
	}

	@Override
	public void onCreate(@Nullable Bundle state) {
		super.onCreate(state);

		Intent i = getIntent();
		int id = i.getIntExtra(CONTACT_ID, -1);
		if (id == -1) throw new IllegalStateException("Contact ID required");
		contactId = new ContactId(id);

		viewModel.setContactId(contactId);
		viewModel.checkConnectionStatus(connectionRegistry);
		prefs = getProfilePrefs(this);

		setContentView(R.layout.activity_chat_settings);
		setTitle(R.string.chat_settings);

		Toolbar toolbar = findViewById(R.id.toolbar);
		setSupportActionBar(toolbar);
		if (getSupportActionBar() != null) {
			getSupportActionBar().setDisplayHomeAsUpEnabled(true);
			getSupportActionBar().setDisplayShowTitleEnabled(false);
		}

		contactAvatar = findViewById(R.id.contact_avatar);
		contactName = findViewById(R.id.contact_name);
		contactStatus = findViewById(R.id.contact_status);
		contactPresence = findViewById(R.id.contact_presence);
		verifiedPill = findViewById(R.id.verified_pill);
		nicknameValue = findViewById(R.id.nickname_value);
		safetyNumberState = findViewById(R.id.safety_number_state);
		muteNotificationsSwitch = findViewById(R.id.mute_notifications_switch);
		vibrationSwitch = findViewById(R.id.vibration_switch);
		findViewById(R.id.mute_notifications_option).setOnClickListener(
				v -> muteNotificationsSwitch.toggle());
		findViewById(R.id.vibration_option).setOnClickListener(
				v -> vibrationSwitch.toggle());
		securityLevelTitle = findViewById(R.id.security_level_title);
		securityLevelDescription = findViewById(R.id.security_level_description);
		disappearingMessagesValue = findViewById(R.id.disappearing_messages_value);
		findViewById(R.id.disappearing_messages_option).setOnClickListener(
				v -> showDisappearingMessagesDialog());
		findViewById(R.id.quick_timer).setOnClickListener(
				v -> showDisappearingMessagesDialog());
		findViewById(R.id.quick_media).setOnClickListener(v -> openAllMedia());
		findViewById(R.id.all_media_row).setOnClickListener(
				v -> openAllMedia());

		View quickCall = findViewById(R.id.quick_call_column);
		quickCall.setVisibility(i.getBooleanExtra(EXTRA_CAN_CALL, false)
				? View.VISIBLE : View.GONE);
		findViewById(R.id.quick_call).setOnClickListener(
				v -> finishWith(ACTION_CALL));
		View introduceRow = findViewById(R.id.introduce_row);
		introduceRow.setVisibility(
				i.getBooleanExtra(EXTRA_CAN_INTRODUCE, false)
						? View.VISIBLE : View.GONE);
		introduceRow.setOnClickListener(v -> finishWith(ACTION_INTRODUCE));
		boolean fromChat = i.getBooleanExtra(EXTRA_FROM_CHAT, false);
		View clearRow = findViewById(R.id.clear_chat_row);
		View deleteRow = findViewById(R.id.delete_contact_row);
		((View) clearRow.getParent()).setVisibility(fromChat
				? View.VISIBLE : View.GONE);
		clearRow.setOnClickListener(v -> finishWith(ACTION_CLEAR_CHAT));
		deleteRow.setOnClickListener(v -> finishWith(ACTION_DELETE_CONTACT));

		findViewById(R.id.nickname_row).setOnClickListener(v -> {
			if (viewModel.getContactItem().getValue() == null) return;
			AliasDialogFragment.newInstance().show(
					getSupportFragmentManager(), AliasDialogFragment.TAG);
		});
		View safetyNumberRow = findViewById(R.id.safety_number_row);
		safetyNumberRow.setVisibility(View.GONE);
		safetyNumberRow.setOnClickListener(v -> {
			Intent safety = new Intent(this, SafetyNumberActivity.class);
			safety.putExtra(CONTACT_ID, contactId.getInt());
			startActivity(safety);
		});

		keysOutOfSyncCard = findViewById(R.id.keys_out_of_sync_card);
		keysOutOfSyncTitle = findViewById(R.id.keys_out_of_sync_title);
		keysOutOfSyncMessage = findViewById(R.id.keys_out_of_sync_message);
		findViewById(R.id.readd_contact_button).setOnClickListener(
				v -> readdContact());
		ContactConnectionSection connectionSection =
				new ContactConnectionSection(findViewById(R.id.connection_rows));
		connectionViewModel.setContactId(contactId);
		connectionViewModel.getLines().observe(this, connectionSection::show);
		viewModel.areKeysOutOfSync().observe(this, outOfSync ->
				updateKeysCard());
		viewModel.areKeysNotRenewing().observe(this, notRenewing ->
				updateKeysCard());

		viewModel.getIdentityKeys().observeEvent(this, keys -> {
			if (keys != null) safetyNumberRow.setVisibility(View.VISIBLE);
		});
		viewModel.loadIdentityKeys();
		viewModel.getAutoDeleteTimer().observe(this, timer -> {
			if (timer != null) {
				disappearingMessagesValue.setText(DisappearingTimers.label(this, timer));
			}
		});

		viewModel.getContactItem().observe(this, contactItem -> {
			if (contactItem != null) {
				setAvatar(contactAvatar, contactItem);
				contactName.setText(com.professor.zerion.android.util.DisplayNames.clean(
						contactItem.getContact().getAuthor().getName()));
				String alias = contactItem.getContact().getAlias();
				nicknameValue.setText(alias == null ? "" : alias);

				contactAvatar.setOnClickListener(v -> showAvatarFullScreen(contactItem));
				boolean hybridSig = contactItem.getContact()
						.hasHybridSigCapability();
				if (contactItem.isPostQuantum() && hybridSig) {
					securityLevelTitle.setText(R.string.security_level_post_quantum);
					securityLevelDescription.setText(
							R.string.security_level_post_quantum_description);
				} else if (contactItem.isPostQuantum()) {
					securityLevelTitle.setText(
							R.string.security_level_post_quantum);
					securityLevelDescription.setText(
							R.string.security_level_legacy_auth_description);
				} else {
					securityLevelTitle.setText(R.string.security_level_classical);
					securityLevelDescription.setText(
							R.string.security_level_classical_description);
				}
			}
		});
		viewModel.isContactConnected().observe(this, connected -> {
			if (connected != null) {
				contactStatus.setText(connected ? R.string.online : R.string.offline);
				contactPresence.setBackgroundResource(connected
						? R.drawable.bg_presence_online
						: R.drawable.bg_presence_offline);
			}
		});

		viewModel.getContactDisplayName().observe(this, name -> {
			if (name != null) {
				contactName.setText(name);
			}
		});

		viewModel.getContactItem().observe(this, contactItem -> {
			boolean verified = contactItem != null
					&& contactItem.getAuthorInfo().getStatus()
					== AuthorInfo.Status.VERIFIED;
			verifiedPill.setVisibility(verified ? View.VISIBLE : View.GONE);
			safetyNumberState.setVisibility(verified
					? View.VISIBLE : View.GONE);
		});

		loadSettings();

		muteNotificationsSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			prefs.edit().putBoolean(PREF_MUTE_PREFIX + contactId.getInt(), isChecked).apply();
		});

		vibrationSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
			prefs.edit().putBoolean(PREF_VIBRATION_PREFIX + contactId.getInt(), isChecked).apply();
		});
	}

	private void finishWith(int action) {
		Intent result = new Intent();
		result.putExtra(EXTRA_ACTION, action);
		setResult(RESULT_OK, result);
		finish();
	}

	private void openAllMedia() {
		Intent media = new Intent(this, AllMediaActivity.class);
		media.putExtra(CONTACT_ID, contactId.getInt());
		startActivity(media);
	}

	private void loadSettings() {
		boolean isMuted = prefs.getBoolean(PREF_MUTE_PREFIX + contactId.getInt(), false);
		muteNotificationsSwitch.setChecked(isMuted);

		boolean vibrationEnabled = prefs.getBoolean(PREF_VIBRATION_PREFIX + contactId.getInt(), true);
		vibrationSwitch.setChecked(vibrationEnabled);

	}

	@Override
	public boolean onSupportNavigateUp() {
		onBackPressed();
		return true;
	}

	public static boolean isContactMuted(Context context, ContactId contactId) {
		return isContactMuted(getProfilePrefs(context), contactId);
	}

	static boolean isContactMuted(SharedPreferences prefs,
			ContactId contactId) {
		return prefs.getBoolean(PREF_MUTE_PREFIX + contactId.getInt(), false);
	}

	public static boolean isVibrationEnabled(Context context, ContactId contactId) {
		return isVibrationEnabled(getProfilePrefs(context), contactId);
	}

	static boolean isVibrationEnabled(SharedPreferences prefs,
			ContactId contactId) {
		return prefs.getBoolean(PREF_VIBRATION_PREFIX + contactId.getInt(), true);
	}

	public static long getDisappearingTimer(Context context, ContactId contactId) {
		return getDisappearingTimer(getProfilePrefs(context), contactId);
	}

	static long getDisappearingTimer(SharedPreferences prefs,
			ContactId contactId) {
		return prefs.getLong(PREF_TIMER_PREFIX + contactId.getInt(), 0);
	}

	public static void forgetContact(Context context, ContactId contactId) {
		forgetContact(getProfilePrefs(context), contactId);
	}

	static void forgetContact(SharedPreferences prefs, ContactId contactId) {
		int id = contactId.getInt();
		prefs.edit()
				.remove(PREF_MUTE_PREFIX + id)
				.remove(PREF_VIBRATION_PREFIX + id)
				.remove(PREF_TIMER_PREFIX + id)
				.apply();
	}

	private static SharedPreferences getProfilePrefs(Context context) {
		return AppModule.getAndroidComponent(context).profilePreferences();
	}

	private void showAvatarFullScreen(com.professor.zerion.android.contact.ContactItem contactItem) {
		android.app.Dialog dialog = com.professor.zerion.android.security
				.SecureDialogs.protectSecret(new android.app.Dialog(this,
						android.R.style.Theme_Black_NoTitleBar_Fullscreen));
		dialog.setContentView(R.layout.dialog_avatar_fullscreen);

		ImageView fullScreenAvatar = dialog.findViewById(R.id.fullscreen_avatar);
		ImageView closeButton = dialog.findViewById(R.id.close_button);

		setAvatar((com.google.android.material.imageview.ShapeableImageView) fullScreenAvatar, contactItem);

		closeButton.setOnClickListener(v -> dialog.dismiss());

		dialog.findViewById(R.id.dialog_background).setOnClickListener(v -> dialog.dismiss());

		dialog.show();
	}

	private void showDisappearingMessagesDialog() {
		DisappearingTimers.showChatTimerDialog(this,
				viewModel.getAutoDeleteTimer().getValue(),
				viewModel::setAutoDeleteTimer);
	}

	private void readdContact() {
		Intent i = new Intent(this, com.professor.zerion.android.contact.add
				.remote.AddContactActivity.class);
		i.putExtra(com.professor.zerion.android.contact.add.remote
				.AddContactActivity.EXTRA_RE_ADD_CONTACT, true);
		startActivity(i);
	}

	private void updateKeysCard() {
		boolean outOfSync = Boolean.TRUE.equals(
				viewModel.areKeysOutOfSync().getValue());
		boolean notRenewing = Boolean.TRUE.equals(
				viewModel.areKeysNotRenewing().getValue());
		if (outOfSync) {
			keysOutOfSyncTitle.setText(
					R.string.identity_keys_out_of_sync_title);
			keysOutOfSyncMessage.setText(
					R.string.identity_keys_out_of_sync_message);
		} else if (notRenewing) {
			keysOutOfSyncTitle.setText(
					R.string.identity_keys_not_renewing_title);
			keysOutOfSyncMessage.setText(
					R.string.identity_keys_not_renewing_message);
		}
		keysOutOfSyncCard.setVisibility(outOfSync || notRenewing
				? View.VISIBLE : View.GONE);
	}
}
