package com.professor.zerion.android.settings;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.color.MaterialColors;
import com.professor.zerion.R;
import com.professor.zerion.android.channel.ChannelSheets;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.AttrRes;
import androidx.annotation.StringRes;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class ConnectionsOfflineSheet {

	enum Mesh {
		RUNNING,
		TURNS_ON,
		UNSUPPORTED
	}

	private ConnectionsOfflineSheet() {
	}

	static Mesh mesh(boolean supported, boolean running) {
		if (!supported) return Mesh.UNSUPPORTED;
		return running ? Mesh.RUNNING : Mesh.TURNS_ON;
	}

	@StringRes
	static int internetValue(Mesh mesh) {
		return mesh == Mesh.UNSUPPORTED ? R.string.sy_offline_value_unchanged
				: R.string.sy_offline_value_stopped;
	}

	@AttrRes
	static int internetColor(Mesh mesh) {
		return mesh == Mesh.UNSUPPORTED ? R.attr.zerionColorOnSurface
				: R.attr.zerionColorWarning;
	}

	@StringRes
	static int meshValue(Mesh mesh) {
		switch (mesh) {
			case RUNNING:
				return R.string.sy_offline_value_reachable;
			case TURNS_ON:
				return R.string.sy_offline_value_mesh_turns_on;
			default:
				return R.string.sy_offline_value_unavailable;
		}
	}

	@AttrRes
	static int meshColor(Mesh mesh) {
		switch (mesh) {
			case RUNNING:
				return R.attr.zerionColorSuccess;
			case TURNS_ON:
				return R.attr.zerionColorOnSurface;
			default:
				return R.attr.zerionColorWarning;
		}
	}

	static BottomSheetDialog show(Context ctx, Mesh mesh, Runnable onConfirm,
			Runnable onCancel) {
		View content = LayoutInflater.from(ctx)
				.inflate(R.layout.sheet_sy_offline_confirm, null, false);
		TextView internet =
				content.findViewById(R.id.sy_offline_internet_value);
		internet.setText(internetValue(mesh));
		internet.setTextColor(
				MaterialColors.getColor(internet, internetColor(mesh)));
		TextView nearby = content.findViewById(R.id.sy_offline_mesh_value);
		nearby.setText(meshValue(mesh));
		nearby.setTextColor(MaterialColors.getColor(nearby, meshColor(mesh)));
		BottomSheetDialog dialog = ChannelSheets.create(ctx, content, false);
		boolean[] confirmed = {false};
		content.findViewById(R.id.sy_offline_confirm).setOnClickListener(v -> {
			confirmed[0] = true;
			dialog.dismiss();
			onConfirm.run();
		});
		content.findViewById(R.id.sy_offline_cancel)
				.setOnClickListener(v -> dialog.dismiss());
		dialog.setOnDismissListener(d -> {
			if (!confirmed[0]) onCancel.run();
		});
		dialog.show();
		return dialog;
	}
}
