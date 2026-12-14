package com.professor.zerion.android.settings;

import android.app.Dialog;
import android.os.Looper;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.backup.AccountTransferManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import androidx.fragment.app.FragmentActivity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class TransferCodeDialogTest {

	private final List<String> entered = new ArrayList<>();
	private int cancelled;

	private Dialog open() {
		FragmentActivity host = Robolectric.buildActivity(
				FragmentActivity.class).setup().get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
		Dialog dialog = TransferCodeDialog.create(host,
				new TransferCodeDialog.Listener() {
					@Override
					public void entered(String code) {
						entered.add(code);
					}

					@Override
					public void cancelled() {
						cancelled++;
					}
				});
		dialog.show();
		shadowOf(Looper.getMainLooper()).idle();
		return dialog;
	}

	@Test
	public void theCodeScreenBlocksScreenshots() {
		Dialog dialog = open();
		int flags = dialog.getWindow().getAttributes().flags;
		assertTrue((flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
	}

	@Test
	public void thereIsOneBoxPerDigitOfTheCode() {
		Dialog dialog = open();
		ViewGroup boxes = dialog.findViewById(R.id.sy_code_boxes);
		assertEquals(AccountTransferManager.CODE_DIGITS,
				boxes.getChildCount());
	}

	@Test
	public void sendIsOfferedOnlyForAFullCode() {
		Dialog dialog = open();
		EditText input = dialog.findViewById(R.id.sy_code_input);
		assertFalse(dialog.findViewById(R.id.sy_code_send).isEnabled());
		input.setText("12345");
		assertFalse(dialog.findViewById(R.id.sy_code_send).isEnabled());
		dialog.findViewById(R.id.sy_code_send).performClick();
		assertTrue(entered.isEmpty());
		assertTrue(dialog.isShowing());
		input.setText("123456");
		assertTrue(dialog.findViewById(R.id.sy_code_send).isEnabled());
		ViewGroup boxes = dialog.findViewById(R.id.sy_code_boxes);
		assertEquals("4",
				((TextView) boxes.getChildAt(3)).getText().toString());
	}

	@Test
	public void aLongerCodeCannotBeTyped() {
		Dialog dialog = open();
		EditText input = dialog.findViewById(R.id.sy_code_input);
		input.setText("12345678");
		assertTrue(input.getText().length()
				<= AccountTransferManager.CODE_DIGITS);
	}

	@Test
	public void sendHandsOverTheTypedCodeOnceAndCloses() {
		Dialog dialog = open();
		EditText input = dialog.findViewById(R.id.sy_code_input);
		input.setText("654321");
		dialog.findViewById(R.id.sy_code_send).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(1, entered.size());
		assertEquals("654321", entered.get(0));
		assertEquals(0, cancelled);
		assertFalse(dialog.isShowing());
		assertEquals(0, input.getText().length());
	}

	@Test
	public void goingBackCancelsAndHandsOverNothing() {
		Dialog dialog = open();
		EditText input = dialog.findViewById(R.id.sy_code_input);
		input.setText("654321");
		dialog.findViewById(R.id.sy_code_back).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue(entered.isEmpty());
		assertEquals(1, cancelled);
		assertFalse(dialog.isShowing());
	}

	@Test
	public void theHelpersKnowAFullCodeAndEachDigit() {
		assertFalse(TransferCodeDialog.complete(""));
		assertFalse(TransferCodeDialog.complete("12345"));
		assertTrue(TransferCodeDialog.complete("123456"));
		assertEquals("3", TransferCodeDialog.digitAt("123", 2));
		assertEquals("", TransferCodeDialog.digitAt("123", 3));
	}
}
