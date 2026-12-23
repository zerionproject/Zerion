package com.professor.zerion.android.settings;

import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.DecryptionResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.annotation.Nullable;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class AccountPasswordPromptTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final List<Runnable> queued = new ArrayList<>();
	private final Executor later = queued::add;
	private final Handler main = new Handler(Looper.getMainLooper());
	private int granted;
	private int refused;

	private static AppCompatActivity host() {
		AppCompatActivity a = Robolectric.buildActivity(
				AppCompatActivity.class).setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static AccountManager signedIn() {
		AccountManager am = mock(AccountManager.class);
		when(am.hasDatabaseKey()).thenReturn(true);
		when(am.accountExists()).thenReturn(true);
		return am;
	}

	private void request(AppCompatActivity host, AccountManager am,
			Executor executor) {
		AccountPasswordGate.prompt(host, am, executor, main,
				R.string.settings_password_required_title,
				R.string.settings_password_required_message,
				() -> granted++, () -> refused++);
		idle();
	}

	private AlertDialog ask(AppCompatActivity host, AccountManager am) {
		ShadowDialog.reset();
		request(host, am, later);
		AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
		assertNotNull(dialog);
		assertTrue(dialog.isShowing());
		return dialog;
	}

	private void runQueued() throws Exception {
		List<Runnable> tasks = new ArrayList<>(queued);
		queued.clear();
		for (Runnable task : tasks) {
			Thread worker = new Thread(task);
			worker.start();
			worker.join();
		}
		idle();
	}

	private static Button ok(AlertDialog dialog) {
		return dialog.getButton(DialogInterface.BUTTON_POSITIVE);
	}

	private static Button cancel(AlertDialog dialog) {
		return dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
	}

	private static EditText field(AlertDialog dialog) {
		EditText field = find(dialog.getWindow().getDecorView(),
				EditText.class, null);
		assertNotNull(field);
		return field;
	}

	private static TextView checkingMark(AlertDialog dialog) {
		TextView mark = find(dialog.getWindow().getDecorView(),
				TextView.class, dialog.getContext().getString(
						R.string.set11_password_checking));
		assertNotNull(mark);
		return mark;
	}

	@Nullable
	private static <T extends TextView> T find(View v, Class<T> type,
			@Nullable String text) {
		if (type.isInstance(v) && (text == null
				|| text.contentEquals(((TextView) v).getText()))) {
			return type.cast(v);
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				T found = find(g.getChildAt(i), type, text);
				if (found != null) return found;
			}
		}
		return null;
	}

	private String text(int id) {
		return androidx.test.core.app.ApplicationProvider
				.getApplicationContext().getString(id);
	}

	@Test
	public void theDialogStaysOpenWithAProgressMarkWhileThePasswordIsChecked()
			throws Exception {
		AccountManager am = signedIn();
		AlertDialog dialog = ask(host(), am);
		assertFalse(checkingMark(dialog).isShown());

		field(dialog).setText("the account password");
		ok(dialog).performClick();
		idle();

		assertTrue("the dialog stays while the check runs",
				dialog.isShowing());
		assertTrue(checkingMark(dialog).isShown());
		assertFalse(field(dialog).isEnabled());
		assertFalse(ok(dialog).isEnabled());
		assertFalse(cancel(dialog).isEnabled());
		assertEquals("", field(dialog).getText().toString());
		assertEquals(1, queued.size());
		verify(am, never()).verifyPassword(any());
		assertEquals(0, granted);

		runQueued();
		assertFalse(dialog.isShowing());
		assertEquals(1, granted);
		assertEquals(0, refused);
		verify(am, times(1)).verifyPassword(any());
	}

	@Test
	public void aSecondRequestIsRefusedWhileThePromptIsOpenOrChecking()
			throws Exception {
		AccountManager am = signedIn();
		AppCompatActivity host = host();
		AlertDialog dialog = ask(host, am);

		request(host, am, later);
		assertSame(dialog, ShadowDialog.getLatestDialog());
		assertEquals(1, refused);

		field(dialog).setText("the account password");
		ok(dialog).performClick();
		idle();
		request(host, am, later);
		request(host(), am, later);
		assertSame(dialog, ShadowDialog.getLatestDialog());
		assertEquals(3, refused);
		assertEquals(1, queued.size());
		verify(am, never()).accountExists();

		runQueued();
		assertEquals(1, granted);
		AlertDialog next = ask(host, am);
		assertNotSame(dialog, next);
		cancel(next).performClick();
		idle();
		assertFalse(next.isShowing());
		assertEquals(4, refused);
	}

	@Test
	public void theOkButtonAndTheEnterKeyStartOneCheck() throws Exception {
		AccountManager am = signedIn();
		AlertDialog dialog = ask(host(), am);
		EditText field = field(dialog);
		field.setText("the account password");

		ok(dialog).performClick();
		field.onEditorAction(EditorInfo.IME_ACTION_DONE);
		ok(dialog).performClick();
		idle();
		assertEquals(1, queued.size());

		runQueued();
		verify(am, times(1)).verifyPassword(any());
		assertEquals(1, granted);
	}

	@Test
	public void whetherAnAccountExistsIsNotAskedOnTheUiThread()
			throws Exception {
		AccountManager am = mock(AccountManager.class);
		AtomicReference<Thread> askedOn = new AtomicReference<>();
		when(am.accountExists()).thenAnswer(inv -> {
			askedOn.set(Thread.currentThread());
			return true;
		});
		ShadowDialog.reset();
		request(host(), am, later);
		assertNull("nothing waits for the account state on this thread",
				askedOn.get());
		assertNull(ShadowDialog.getLatestDialog());
		assertTrue(AccountPasswordGate.waiting());

		runQueued();
		assertNotNull(askedOn.get());
		assertNotSame(Thread.currentThread(), askedOn.get());
		assertNotNull(ShadowDialog.getLatestDialog());
		assertTrue(ShadowDialog.getLatestDialog().isShowing());
		assertFalse(AccountPasswordGate.waiting());
	}

	@Test
	public void withoutAnAccountTheRequestIsGrantedWithoutADialog()
			throws Exception {
		AccountManager am = mock(AccountManager.class);
		ShadowDialog.reset();
		request(host(), am, later);
		assertEquals(0, granted);
		runQueued();
		assertEquals(1, granted);
		assertNull(ShadowDialog.getLatestDialog());
	}

	private String toastAfter(AccountManager am) throws Exception {
		ShadowToast.reset();
		AlertDialog dialog = ask(host(), am);
		field(dialog).setText("typed");
		ok(dialog).performClick();
		idle();
		runQueued();
		assertFalse(dialog.isShowing());
		assertEquals(0, granted);
		assertEquals(1, refused);
		return ShadowToast.getTextOfLatestToast();
	}

	@Test
	public void aRefusedPasswordIsCalledWrong() throws Exception {
		AccountManager am = signedIn();
		doThrow(new DecryptionException(DecryptionResult.INVALID_PASSWORD))
				.when(am).verifyPassword(any());
		assertEquals(text(R.string.settings_password_wrong), toastAfter(am));
	}

	@Test
	public void aKeystoreFailureIsNotCalledAWrongPassword() throws Exception {
		AccountManager am = signedIn();
		doThrow(new DecryptionException(
				DecryptionResult.KEY_STRENGTHENER_ERROR))
				.when(am).verifyPassword(any());
		assertEquals(text(R.string.set11_password_check_failed),
				toastAfter(am));
	}

	@Test
	public void damagedKeyFilesAreNotCalledAWrongPassword() throws Exception {
		AccountManager am = signedIn();
		doThrow(new DecryptionException(DecryptionResult.KEY_FILES_DAMAGED))
				.when(am).verifyPassword(any());
		assertEquals(text(R.string.set11_password_check_failed),
				toastAfter(am));
	}

	@Test
	public void runningOutOfMemoryInTheCheckIsNotCalledAWrongPassword()
			throws Exception {
		AccountManager am = signedIn();
		doThrow(new OutOfMemoryError("injected"))
				.when(am).verifyPassword(any());
		assertEquals(text(R.string.set11_password_check_failed),
				toastAfter(am));
	}

	@Test
	public void aCheckThatIsNotTakenClosesThePromptAndSaysSo() {
		ThreadPoolExecutor stopped = new ThreadPoolExecutor(0, 1, 1,
				TimeUnit.SECONDS, new SynchronousQueue<>(),
				new ThreadPoolExecutor.DiscardPolicy());
		stopped.shutdown();
		AccountManager am = signedIn();
		AppCompatActivity host = host();
		ShadowDialog.reset();
		ShadowToast.reset();
		request(host, am, stopped);
		AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
		assertNotNull(dialog);
		field(dialog).setText("typed");
		ok(dialog).performClick();
		idle();

		assertFalse(dialog.isShowing());
		assertEquals(1, refused);
		assertEquals(text(R.string.set11_password_check_failed),
				ShadowToast.getTextOfLatestToast());
		assertFalse(AccountPasswordGate.waiting());
		assertFalse(AccountPasswordGate.busy(host));
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
