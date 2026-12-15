package com.professor.zerion.android.channel;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.zerionproject.app.api.channel.ChannelState;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;
import com.professor.zerion.R;
import com.professor.zerion.android.activity.ActivityComponent;
import com.professor.zerion.android.activity.ZerionActivity;
import com.professor.zerion.android.util.DisplayNames;

import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.lifecycle.IoExecutor;
import org.zerionproject.app.api.channel.ChannelApplication;
import org.zerionproject.app.api.channel.ChannelManager;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import javax.inject.Inject;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class ChannelPendingApplicationsActivity extends ZerionActivity {

	private static final String EXTRA_CHANNEL_ID =
			"com.professor.zerion.android.channel.PENDING_CHANNEL_ID";

	public static Intent intent(Context ctx, byte[] channelId) {
		Intent i = new Intent(ctx, ChannelPendingApplicationsActivity.class);
		i.putExtra(EXTRA_CHANNEL_ID, channelId);
		return i;
	}

	@Inject
	ChannelManager channelManager;
	@Inject
	@IoExecutor
	Executor ioExecutor;

	private byte[] channelId = new byte[0];
	private RecyclerView recycler;
	private TextView emptyView;
	private PendingAdapter adapter;
	private Toolbar toolbar;
	private TextView subtitle;
	private TextView waitingChip;
	private View renewButton;
	private View renewNote;
	private boolean approvalRequired = false;

	@Override
	public void injectActivity(ActivityComponent component) {
		component.inject(this);
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		getWindow().setFlags(
				android.view.WindowManager.LayoutParams.FLAG_SECURE,
				android.view.WindowManager.LayoutParams.FLAG_SECURE);
		setContentView(R.layout.activity_channel_pending_applications);

		byte[] cid = getIntent().getByteArrayExtra(EXTRA_CHANNEL_ID);
		if (cid != null) channelId = cid;

		toolbar = findViewById(R.id.pendingApplicationsToolbar);
		setSupportActionBar(toolbar);
		if (getSupportActionBar() != null) {
			getSupportActionBar().setDisplayHomeAsUpEnabled(true);
		}
		toolbar.setNavigationOnClickListener(v -> finish());

		recycler = findViewById(R.id.pendingApplicationsRecycler);
		emptyView = findViewById(R.id.pendingApplicationsEmptyView);
		subtitle = findViewById(R.id.pendingSubtitle);
		waitingChip = findViewById(R.id.pendingWaitingChip);
		renewButton = findViewById(R.id.pendingRenewButton);
		renewNote = findViewById(R.id.pendingRenewNote);
		renewButton.setOnClickListener(v -> confirmRenew());
		adapter = new PendingAdapter(this::confirmApprove, this::confirmDeny,
				this::showCode);
		recycler.setLayoutManager(new LinearLayoutManager(this));
		recycler.setAdapter(adapter);
	}

	@Override
	public void onResume() {
		super.onResume();
		refresh();
	}

	private void refresh() {
		ioExecutor.execute(() -> {
			List<ChannelApplication> apps;
			try {
				apps = channelManager.listPendingApplications(channelId);
			} catch (DbException ex) {
				apps = new ArrayList<>();
			}
			ChannelState state;
			try {
				state = channelManager.getChannel(channelId);
			} catch (DbException ex) {
				state = null;
			}
			List<ChannelApplication> finalApps = apps;
			ChannelState finalState = state;
			runOnUiThread(() -> {
				bindChannel(finalState);
				render(finalApps);
			});
		});
	}

	private void bindChannel(@Nullable ChannelState state) {
		if (state == null) {
			subtitle.setVisibility(View.INVISIBLE);
			renewButton.setVisibility(View.GONE);
			renewNote.setVisibility(View.GONE);
			return;
		}
		approvalRequired = state.requiresApproval();
		subtitle.setText(getString(R.string.gc_two_parts,
				ChannelNames.shown(this, state.getName()),
				ChannelAccessLabel.access(this, state)));
		subtitle.setVisibility(View.VISIBLE);
		boolean renewable = state.weArePublisher()
				&& !state.isPublicChannel();
		renewButton.setVisibility(renewable ? View.VISIBLE : View.GONE);
		renewNote.setVisibility(renewable ? View.VISIBLE : View.GONE);
	}

	private void confirmRenew() {
		new SecureAlertDialogBuilder(this)
				.setTitle(R.string.channels_invite_renew_confirm_title)
				.setMessage(approvalRequired
						? R.string.channels_invite_renew_confirm_message_approval
						: R.string.channels_invite_renew_confirm_message)
				.setPositiveButton(R.string.channels_action_renew_link,
						(d, w) -> renew())
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void renew() {
		ioExecutor.execute(() -> {
			try {
				channelManager.rotateJoinCapability(channelId);
				runOnUiThread(() -> {
					if (isFinishing() || isDestroyed()) return;
					ChannelShare.copyInvite(this, channelManager, ioExecutor,
							channelId);
					refresh();
				});
			} catch (DbException e) {
				runOnUiThread(() -> Toast.makeText(this,
						R.string.channels_invite_rotate_failed,
						Toast.LENGTH_LONG).show());
			}
		});
	}

	private void render(List<ChannelApplication> apps) {
		if (apps.isEmpty()) {
			waitingChip.setVisibility(View.GONE);
		} else {
			waitingChip.setText(getResources().getQuantityString(
					R.plurals.gc_waiting_count, apps.size(), apps.size()));
			waitingChip.setVisibility(View.VISIBLE);
		}
		if (apps.isEmpty()) {
			recycler.setVisibility(View.GONE);
			emptyView.setVisibility(View.VISIBLE);
		} else {
			recycler.setVisibility(View.VISIBLE);
			emptyView.setVisibility(View.GONE);
			adapter.setItems(apps);
		}
		String title = getString(R.string.channels_access_requests_title);
		toolbar.setTitle(title);
		setTitle(title);
	}

	static String fullCode(ChannelApplication app) {
		return ChannelMember.safetyCode(app.getApplicantEd25519(),
				app.getApplicantMlDsa());
	}

	static String shortCode(String full) {
		String[] groups = full.trim().split(" ");
		if (groups.length <= 2) return full.trim();
		return groups[0] + " " + groups[1];
	}

	private void showCode(ChannelApplication app) {
		String code = fullCode(app);
		if (code.isEmpty()) return;
		String shown = DisplayNames.clean(app.getDisplayName()).trim();
		new SecureAlertDialogBuilder(this)
				.setTitle(R.string.channels_member_safety_code)
				.setMessage(getString(
						R.string.channels_member_safety_code_message,
						shown.isEmpty() ? getString(
								R.string.channels_delegations_unnamed_person)
								: shown, code))
				.setPositiveButton(android.R.string.ok, null)
				.show();
	}

	private void confirmApprove(ChannelApplication app) {
		new SecureAlertDialogBuilder(this)
				.setTitle(R.string.channels_pending_approve)
				.setMessage(DisplayNames.clean(app.getDisplayName()))
				.setPositiveButton(R.string.channels_pending_approve,
						(d, w) -> doApprove(app))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void doApprove(ChannelApplication app) {
		ioExecutor.execute(() -> {
			try {
				channelManager.approveApplication(channelId,
						app.getApplicantEd25519());
				runOnUiThread(() -> {
					Toast.makeText(this,
							R.string.channels_pending_approved,
							Toast.LENGTH_SHORT).show();
					refresh();
				});
			} catch (DbException ex) {
				runOnUiThread(() -> Toast.makeText(this,
						R.string.channels_access_request_answer_failed,
						Toast.LENGTH_SHORT).show());
			}
		});
	}

	private void confirmDeny(ChannelApplication app) {
		new SecureAlertDialogBuilder(this)
				.setTitle(R.string.channels_pending_deny)
				.setMessage(DisplayNames.clean(app.getDisplayName()))
				.setPositiveButton(R.string.channels_pending_deny,
						(d, w) -> doDeny(app))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void doDeny(ChannelApplication app) {
		ioExecutor.execute(() -> {
			try {
				channelManager.denyApplication(channelId,
						app.getApplicantEd25519());
				runOnUiThread(() -> {
					Toast.makeText(this,
							R.string.channels_pending_denied,
							Toast.LENGTH_SHORT).show();
					refresh();
				});
			} catch (DbException ex) {
				runOnUiThread(() -> Toast.makeText(this,
						R.string.channels_access_request_answer_failed,
						Toast.LENGTH_SHORT).show());
			}
		});
	}

	private static class PendingAdapter
			extends RecyclerView.Adapter<PendingViewHolder> {

		interface OnAction {
			void onAction(ChannelApplication app);
		}

		private List<ChannelApplication> items = new ArrayList<>();
		private final OnAction onApprove;
		private final OnAction onDeny;
		private final OnAction onCode;

		PendingAdapter(OnAction onApprove, OnAction onDeny, OnAction onCode) {
			this.onApprove = onApprove;
			this.onDeny = onDeny;
			this.onCode = onCode;
		}

		void setItems(List<ChannelApplication> apps) {
			this.items = apps;
			notifyDataSetChanged();
		}

		@NonNull
		@Override
		public PendingViewHolder onCreateViewHolder(
				@NonNull ViewGroup parent, int viewType) {
			View v = LayoutInflater.from(parent.getContext()).inflate(
					R.layout.list_item_channel_pending_application,
					parent, false);
			return new PendingViewHolder(v);
		}

		@Override
		public void onBindViewHolder(@NonNull PendingViewHolder h,
				int position) {
			ChannelApplication app = items.get(position);
			h.bind(app);
			h.approveButton.setOnClickListener(v -> onApprove.onAction(app));
			h.denyButton.setOnClickListener(v -> onDeny.onAction(app));
			h.idLine.setOnClickListener(v -> onCode.onAction(app));
		}

		@Override
		public int getItemCount() {
			return items.size();
		}
	}

	private static class PendingViewHolder
			extends RecyclerView.ViewHolder {

		final TextView name;
		final TextView subtitle;
		final TextView avatar;
		final TextView idLine;
		final View approveButton;
		final View denyButton;

		PendingViewHolder(@NonNull View itemView) {
			super(itemView);
			name = itemView.findViewById(R.id.applicantName);
			subtitle = itemView.findViewById(R.id.applicantSubtitle);
			avatar = itemView.findViewById(R.id.applicantAvatar);
			idLine = itemView.findViewById(R.id.applicantIdLine);
			approveButton = itemView.findViewById(
					R.id.applicantApproveButton);
			denyButton = itemView.findViewById(R.id.applicantDenyButton);
		}

		void bind(ChannelApplication app) {
			android.content.Context ctx = itemView.getContext();
			String shown = DisplayNames.clean(app.getDisplayName()).trim();
			name.setText(shown.isEmpty() ? ctx.getString(
					R.string.channels_delegations_unnamed_person) : shown);
			avatar.setText(shown.isEmpty() ? "?"
					: ChannelSettingsActivity.initial(shown));
			approveButton.setContentDescription(ctx.getString(
					R.string.channels_post_card_parts,
					ctx.getString(R.string.channels_pending_approve),
					name.getText()));
			denyButton.setContentDescription(ctx.getString(
					R.string.channels_post_card_parts,
					ctx.getString(R.string.channels_pending_deny),
					name.getText()));
			String code = fullCode(app);
			if (code.isEmpty()) {
				idLine.setVisibility(View.GONE);
			} else {
				idLine.setText(ctx.getString(R.string.gh_request_id,
						shortCode(code)));
				androidx.core.view.ViewCompat.replaceAccessibilityAction(idLine,
						androidx.core.view.accessibility.AccessibilityNodeInfoCompat
								.AccessibilityActionCompat.ACTION_CLICK,
						ctx.getString(R.string.gh_request_id_action), null);
				idLine.setVisibility(View.VISIBLE);
			}
			subtitle.setText(ctx.getString(
					R.string.channels_access_request_when,
					com.professor.zerion.android.util.HourTimes.withDay(ctx,
							app.getAppliedAtHourMs(),
							System.currentTimeMillis())));
		}
	}
}
