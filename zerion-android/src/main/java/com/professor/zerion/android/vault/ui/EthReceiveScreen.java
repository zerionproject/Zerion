package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.contact.add.remote.QrCodeUtils;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthReceiveScreen {

	interface Host {
		void copy(String address);

		void share(String address);
	}

	final Dialog dialog;
	final TextView address;
	final View gasWarning;

	private EthReceiveScreen(VaultSecureScreen screen) {
		dialog = screen.dialog;
		address = screen.find(R.id.eth_receive_address);
		gasWarning = screen.find(R.id.eth_receive_gas_warning);
	}

	static String qrText(EthAddress a) {
		return "ethereum:" + a.toChecksumString();
	}

	static EthReceiveScreen open(Context ctx, EthAddress a,
			boolean needsGasForTokens, Host host) {
		VaultSecureScreen screen = VaultSecureScreen.open(ctx,
				R.layout.eth_screen_receive);
		EthReceiveScreen made = new EthReceiveScreen(screen);
		String text = a.toChecksumString();
		Bitmap bmp = QrCodeUtils.generateQrCode(qrText(a));
		if (bmp != null) {
			((ImageView) screen.find(R.id.eth_receive_qr)).setImageBitmap(bmp);
		}
		made.address.setText(EthText.emphasised(a));
		made.address.setContentDescription(EthText.grouped(a));
		made.gasWarning.setVisibility(needsGasForTokens ? View.VISIBLE
				: View.GONE);
		screen.find(R.id.eth_receive_back).setOnClickListener(
				v -> made.dialog.dismiss());
		screen.find(R.id.eth_receive_copy).setOnClickListener(
				v -> host.copy(text));
		screen.find(R.id.eth_receive_share).setOnClickListener(
				v -> host.share(text));
		return made;
	}
}
