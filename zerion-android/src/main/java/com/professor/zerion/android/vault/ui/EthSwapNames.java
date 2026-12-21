package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthSwapNames {

	static final String GAP = "  ";
	static final int ID_LEAD = 6;
	static final int ID_TAIL = 4;
	static final String ID_GAP = "\u2026";

	static final class Group {

		final String network;
		final List<SwapAsset> assets;

		Group(String network, List<SwapAsset> assets) {
			this.network = network;
			this.assets = Collections.unmodifiableList(assets);
		}
	}

	private EthSwapNames() {
	}

	static String network(SwapAsset asset) {
		SwapChain chain = asset.chainInfo();
		return chain == null ? asset.chain : chain.display;
	}

	static String standard(SwapAsset asset) {
		SwapChain chain = asset.chainInfo();
		return chain == null || !asset.isToken() ? "" : chain.tokenStandard();
	}

	static List<String> tags(SwapAsset asset) {
		List<String> out = new ArrayList<>();
		out.add(network(asset));
		String standard = standard(asset);
		if (!standard.isEmpty()) out.add(standard);
		return out;
	}

	static String tagLine(SwapAsset asset) {
		StringBuilder sb = new StringBuilder();
		for (String tag : tags(asset)) {
			if (sb.length() > 0) sb.append(GAP);
			sb.append(tag);
		}
		return sb.toString();
	}

	static boolean showsId(SwapAsset asset) {
		return asset.own == null && asset.isToken();
	}

	static String contract(SwapAsset asset) {
		SwapChain chain = asset.chainInfo();
		return chain != null && chain.evm() ? asset.contractLower()
				: asset.contract;
	}

	static String shortContract(SwapAsset asset) {
		String id = contract(asset);
		if (id.length() <= ID_LEAD + ID_GAP.length() + ID_TAIL) return id;
		return id.substring(0, ID_LEAD) + ID_GAP
				+ id.substring(id.length() - ID_TAIL);
	}

	private static boolean alike(SwapAsset asset, SwapAsset other) {
		return other.isToken() && !contract(other).equals(contract(asset))
				&& shortContract(other).equals(shortContract(asset));
	}

	static String contractLine(SwapAsset asset, List<SwapAsset> listed) {
		for (ThorAsset own : ThorAsset.values()) {
			if (alike(asset, SwapAsset.of(own))) return contract(asset);
		}
		for (SwapAsset other : listed) {
			if (alike(asset, other)) return contract(asset);
		}
		return shortContract(asset);
	}

	static CharSequence tagText(Context ctx, SwapAsset asset) {
		float density = ctx.getResources().getDisplayMetrics().density;
		int fill = MaterialColors.getColor(ctx, R.attr.zerionColorSurface, 0);
		int stroke = MaterialColors.getColor(ctx, R.attr.zerionColorOutline, 0);
		SpannableStringBuilder sb = new SpannableStringBuilder();
		for (String tag : tags(asset)) {
			if (sb.length() > 0) sb.append(GAP);
			int start = sb.length();
			sb.append(tag);
			sb.setSpan(new Tag(fill, stroke, density), start, sb.length(),
					Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
		return sb;
	}

	static void show(TextView badge, TextView symbol, TextView tags,
			SwapAsset asset) {
		EthSwapScreens.badge(badge, asset.symbol);
		symbol.setText(asset.symbol);
		tags.setText(tagText(tags.getContext(), asset));
	}

	static void show(View line, SwapAsset asset) {
		show(line.findViewById(R.id.eth_sw9_asset_badge),
				line.findViewById(R.id.eth_sw9_asset_symbol),
				line.findViewById(R.id.eth_sw9_asset_tags), asset);
		line.setContentDescription(spoken(line.getContext(), asset));
	}

	static String spoken(Context ctx, SwapAsset asset) {
		String standard = standard(asset);
		String onChain = ctx.getString(R.string.eth_swap_asset_on_chain,
				asset.symbol, network(asset));
		return standard.isEmpty() ? onChain : onChain + ", " + standard;
	}

	private static int rank(@Nullable SwapChain chain) {
		if (chain == null) return 3;
		for (ThorAsset own : ThorAsset.values()) {
			if (SwapAsset.of(own).chainInfo() == chain) {
				return own == ThorAsset.BTC ? 0 : 1;
			}
		}
		return 2;
	}

	private static int kind(SwapAsset asset) {
		return asset.own != null ? 0 : asset.isToken() ? 2 : 1;
	}

	static List<Group> groups(List<SwapAsset> assets) {
		List<SwapAsset> sorted = new ArrayList<>(assets);
		Collections.sort(sorted, (x, y) -> {
			int byRank = Integer.compare(rank(x.chainInfo()),
					rank(y.chainInfo()));
			if (byRank != 0) return byRank;
			int byNetwork = network(x).toLowerCase(Locale.ROOT).compareTo(
					network(y).toLowerCase(Locale.ROOT));
			if (byNetwork != 0) return byNetwork;
			int byKind = Integer.compare(kind(x), kind(y));
			if (byKind != 0) return byKind;
			ThorAsset ox = x.own;
			ThorAsset oy = y.own;
			if (ox != null && oy != null) {
				return Integer.compare(ox.ordinal(), oy.ordinal());
			}
			int bySymbol = x.symbol.compareTo(y.symbol);
			return bySymbol != 0 ? bySymbol : x.pool().compareTo(y.pool());
		});
		List<Group> out = new ArrayList<>();
		String network = null;
		List<SwapAsset> members = new ArrayList<>();
		for (SwapAsset a : sorted) {
			String name = network(a);
			if (network != null && !network.equals(name)) {
				out.add(new Group(network, members));
				members = new ArrayList<>();
			}
			network = name;
			members.add(a);
		}
		if (network != null) out.add(new Group(network, members));
		return out;
	}

	static final class Tag extends ReplacementSpan {

		private final int fill;
		private final int stroke;
		private final float pad;
		private final float radius;
		private final float line;
		private final RectF box = new RectF();

		Tag(int fill, int stroke, float density) {
			this.fill = fill;
			this.stroke = stroke;
			this.pad = 6f * density;
			this.radius = 6f * density;
			this.line = Math.max(1f, density);
		}

		@Override
		public int getSize(Paint paint, CharSequence text, int start, int end,
				@Nullable Paint.FontMetricsInt fm) {
			return Math.round(paint.measureText(text, start, end) + 2f * pad);
		}

		@Override
		public void draw(Canvas canvas, CharSequence text, int start, int end,
				float x, int top, int y, int bottom, Paint paint) {
			float width = paint.measureText(text, start, end) + 2f * pad;
			int colour = paint.getColor();
			Paint.Style style = paint.getStyle();
			float strokeWidth = paint.getStrokeWidth();
			box.set(x + line / 2f, y + paint.ascent() - line,
					x + width - line / 2f, y + paint.descent() + line);
			paint.setStyle(Paint.Style.FILL);
			paint.setColor(fill);
			canvas.drawRoundRect(box, radius, radius, paint);
			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(line);
			paint.setColor(stroke);
			canvas.drawRoundRect(box, radius, radius, paint);
			paint.setStyle(style);
			paint.setStrokeWidth(strokeWidth);
			paint.setColor(colour);
			canvas.drawText(text, start, end, x + pad, y, paint);
		}
	}
}
