package com.professor.zerion.android.settings;

import android.os.Looper;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.zerionproject.core.api.connection.ContactConnectionDiagnostics;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager;

import java.util.Arrays;

import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class RenewalWaitingPageTest {

	private static FragmentActivity host() {
		FragmentActivity host = Robolectric.buildActivity(
				FragmentActivity.class).setup().get();
		host.setTheme(R.style.ZerionTheme_NoActionBar);
		return host;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static RenewalWaitingFragment open(FragmentActivity host) {
		RenewalWaitingFragment page = new RenewalWaitingFragment();
		host.getSupportFragmentManager().beginTransaction()
				.add(android.R.id.content, page, "page")
				.addToBackStack(null)
				.commit();
		host.getSupportFragmentManager().executePendingTransactions();
		idle();
		return page;
	}

	@Test
	public void theAvatarLetterIsTheFirstCharacterOfTheName() {
		assertEquals("M", RenewalWaitingFragment.initial("mara"));
		assertEquals("T", RenewalWaitingFragment.initial("  tomas k"));
		assertEquals("", RenewalWaitingFragment.initial("   "));
		String astral = new String(Character.toChars(0x1F600)) + "x";
		assertEquals(new String(Character.toChars(0x1F600)),
				RenewalWaitingFragment.initial(astral));
	}

	@Test
	public void withoutASourceThePageClosesInsteadOfShowingNothing() {
		FragmentActivity host = host();
		open(host);
		assertNull(host.getSupportFragmentManager()
				.findFragmentByTag("page"));
	}

	private static Contact contact(String alias) {
		Contact c = mock(Contact.class);
		when(c.getAlias()).thenReturn(alias);
		return c;
	}

	@Test
	public void thePageListsTheWaitingContactsWithACount() throws Exception {
		FragmentActivity host = host();
		ContactConnectionDiagnostics diagnostics =
				mock(ContactConnectionDiagnostics.class);
		ContactManager contacts = mock(ContactManager.class);
		ContactId first = new ContactId(1);
		ContactId second = new ContactId(2);
		when(diagnostics.getContactsHoldingAddressChange())
				.thenReturn(Arrays.asList(first, second));
		Contact mara = contact("Mara");
		Contact tomas = contact("Tomas");
		when(contacts.getContact(first)).thenReturn(mara);
		when(contacts.getContact(second)).thenReturn(tomas);
		new ViewModelProvider(host).get(RenewalWaitSource.class).provide(
				Runnable::run, diagnostics, contacts);
		open(host);
		assertNotNull(host.getSupportFragmentManager()
				.findFragmentByTag("page"));
		TextView header = host.findViewById(R.id.renewal_waiting_header);
		ViewGroup list = host.findViewById(R.id.renewal_waiting_list);
		assertNotNull(header);
		assertEquals(host.getResources().getQuantityString(
				R.plurals.sy_renewal_waiting_on, 2, 2),
				header.getText().toString());
		assertEquals(2, list.getChildCount());
		TextView name = list.getChildAt(1)
				.findViewById(R.id.renewal_waiting_name);
		assertEquals("Tomas", name.getText().toString());
		TextView avatar = list.getChildAt(1)
				.findViewById(R.id.renewal_waiting_avatar);
		assertEquals("T", avatar.getText().toString());
		assertTrue(list.getChildAt(0).isClickable());
	}

	@Test
	public void thePageClosesOnceNobodyIsWaiting() {
		FragmentActivity host = host();
		new ViewModelProvider(host).get(RenewalWaitSource.class).provide(
				Runnable::run, mock(ContactConnectionDiagnostics.class),
				mock(ContactManager.class));
		open(host);
		host.getSupportFragmentManager().executePendingTransactions();
		idle();
		assertNull(host.getSupportFragmentManager()
				.findFragmentByTag("page"));
	}
}
