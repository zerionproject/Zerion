package com.professor.zerion.android.account;

import com.professor.zerion.R;
import com.professor.zerion.android.BriarUiTestComponent;
import com.professor.zerion.android.UiTest;
import com.professor.zerion.android.navdrawer.NavDrawerActivity;
import com.professor.zerion.android.splash.SplashScreenActivity;
import org.junit.Test;
import org.junit.runner.RunWith;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isRoot;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static com.professor.zerion.android.ViewActions.waitFor;
import static com.professor.zerion.android.ViewActions.waitUntilMatches;

@RunWith(AndroidJUnit4.class)
public class SignInTestCreateAccount extends UiTest {

	@Override
	protected void inject(BriarUiTestComponent component) {
		component.inject(this);
	}

	@Test
	public void createAccount() throws Exception {
		accountManager.deleteAccount();
		accountManager.createAccount(USERNAME, PASSWORD);

		startActivity(SplashScreenActivity.class);
		lifecycleManager.waitForStartup();
		waitFor(NavDrawerActivity.class);

		onView(withId(R.id.profileIcon))
				.check(matches(isDisplayed()))
				.perform(click());

		onView(isRoot()).perform(waitUntilMatches(
				hasDescendant(withId(R.id.sign_out_card))));
		onView(withId(R.id.sign_out_card))
				.perform(scrollTo(), click());
		lifecycleManager.waitForShutdown();
	}

}
