package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;

@RunWith(AndroidJUnit4.class)
public class XmrSendUiRenderTest {

	private static final int WIDTH = 1080;

	private Context themed() {
		Context base = ApplicationProvider.getApplicationContext();
		return new ContextThemeWrapper(base, R.style.ZerionTheme_NoActionBar);
	}

	private void renderToPng(View v, String name) throws Exception {
		int wSpec = View.MeasureSpec.makeMeasureSpec(WIDTH,
				View.MeasureSpec.EXACTLY);
		int hSpec = View.MeasureSpec.makeMeasureSpec(0,
				View.MeasureSpec.UNSPECIFIED);
		v.measure(wSpec, hSpec);
		int h = Math.max(v.getMeasuredHeight(), 100);
		v.layout(0, 0, WIDTH, h);
		Bitmap bmp = Bitmap.createBitmap(WIDTH, h, Bitmap.Config.ARGB_8888);
		Canvas c = new Canvas(bmp);
		c.drawColor(Color.WHITE);
		v.draw(c);
		File dir = ApplicationProvider.getApplicationContext()
				.getExternalFilesDir(null);
		File out = new File(dir, name);
		try (FileOutputStream fos = new FileOutputStream(out)) {
			bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
		}
	}

	@Test
	public void renderSendInput() throws Exception {
		Context ctx = themed();
		View v = LayoutInflater.from(ctx).inflate(R.layout.dialog_xmr_send,
				null, false);
		((TextView) v.findViewById(R.id.xr_send_type))
				.setText("Address type: Subaddress");
		v.findViewById(R.id.xr_send_type).setVisibility(View.VISIBLE);
		com.google.android.material.button.MaterialButtonToggleGroup prio =
				v.findViewById(R.id.xmr_priority_toggle);
		prio.check(R.id.xmr_prio_normal);
		renderToPng(v, "xmr_send_input.png");
	}

	@Test
	public void renderSendResult() throws Exception {
		Context ctx = themed();
		View v = LayoutInflater.from(ctx).inflate(R.layout.wtx_sent, null,
				false);
		((TextView) v.findViewById(R.id.wtx_sent_headline)).setText("Sent");
		TextView amt = v.findViewById(R.id.wtx_sent_amount);
		amt.setText("0.25000000 XMR");
		amt.setVisibility(View.VISIBLE);
		((TextView) v.findViewById(R.id.wtx_sent_next)).setText(
				"The transaction is broadcasting. It will appear as pending "
						+ "until the network confirms it.");
		android.widget.LinearLayout rows = v.findViewById(R.id.wtx_sent_rows);
		View row = LayoutInflater.from(ctx).inflate(R.layout.wtx_row_copy,
				rows, false);
		((TextView) row.findViewById(R.id.wtx_row_label))
				.setText("Transaction ID");
		((TextView) row.findViewById(R.id.wtx_row_value)).setText(
				"2b4d9f1c8a7e6035bd2149f0c7ea88b13d5f6072a9c1e4d8f0b3a25c7e9014fd");
		rows.addView(row);
		renderToPng(v, "xmr_send_result.png");
	}

	@Test
	public void renderTxDetail() throws Exception {
		Context ctx = themed();
		View v = LayoutInflater.from(ctx).inflate(R.layout.wtx_detail, null,
				false);
		((TextView) v.findViewById(R.id.wtx_headline))
				.setText("+0.10600000 XMR");
		((TextView) v.findViewById(R.id.wtx_pill)).setText("Confirmed");
		android.widget.LinearLayout rows = v.findViewById(
				R.id.wtx_details_rows);
		addDetailRow(ctx, rows, "Date", "31 Aug 2026, 14:22");
		addDetailRow(ctx, rows, "Amount", "0.10600000 XMR");
		addDetailRow(ctx, rows, "Network fee", "Paid by the sender");
		android.widget.LinearLayout more = v.findViewById(R.id.wtx_more_rows);
		addDetailRow(ctx, more, "Confirmations", "42");
		addDetailRow(ctx, more, "Block", "3209774");
		renderToPng(v, "xmr_tx_detail.png");
	}

	private static void addDetailRow(Context ctx, android.widget.LinearLayout box,
			String label, String value) {
		View row = LayoutInflater.from(ctx).inflate(R.layout.wtx_row_value,
				box, false);
		((TextView) row.findViewById(R.id.wtx_row_label)).setText(label);
		((TextView) row.findViewById(R.id.wtx_row_value)).setText(value);
		box.addView(row);
	}

	@Test
	public void renderSendReview() throws Exception {
		Context ctx = themed();
		View v = LayoutInflater.from(ctx).inflate(
				R.layout.dialog_xmr_send_review, null, false);
		((TextView) v.findViewById(R.id.review_amount)).setText("0.25000000 XMR");
		((TextView) v.findViewById(R.id.review_to)).setText(
				"48jewbG1ye8v6b6yQ7kY6C6xXhabQx1w2P8kС9y2mZ4t7pK3fS9nR2dV5aQ8cU7"
						+ "bT6mN1oP4rW3xY2zA9sD8fG5hJ");
		((TextView) v.findViewById(R.id.review_type)).setText("Standard");
		((TextView) v.findViewById(R.id.review_fee)).setText("0.00003210 XMR");
		((TextView) v.findViewById(R.id.review_total)).setText("0.25003210 XMR");
		((TextView) v.findViewById(R.id.review_from)).setText("From  Savings");
		renderToPng(v, "xmr_send_review.png");
	}
}
