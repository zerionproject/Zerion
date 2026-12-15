package com.professor.zerion.android.account;

import android.app.Application;

import org.briarproject.android.dontkillmelib.DozeHelper;
import org.zerionproject.core.api.account.AccountManager;
import org.zerionproject.core.api.crypto.PasswordStrengthEstimator;
import org.zerionproject.core.api.lifecycle.IoExecutor;
import com.professor.zerion.android.viewmodel.LiveEvent;
import com.professor.zerion.android.viewmodel.MutableLiveEvent;
import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.util.concurrent.Executor;

import javax.inject.Inject;

import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import static com.professor.zerion.android.account.SetupViewModel.State.AUTHOR_NAME;
import static com.professor.zerion.android.account.SetupViewModel.State.CREATED;
import static com.professor.zerion.android.account.SetupViewModel.State.DOZE;
import static com.professor.zerion.android.account.SetupViewModel.State.FAILED;
import static com.professor.zerion.android.account.SetupViewModel.State.SET_PASSWORD;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
class SetupViewModel extends AndroidViewModel {
	enum State {AUTHOR_NAME, SET_PASSWORD, DOZE, CREATED, FAILED}

	@Nullable
	private String authorName;
	@Nullable
	private char[] password;
	private volatile boolean accountExisted = false;
	private final MutableLiveEvent<State> state = new MutableLiveEvent<>();
	private final MutableLiveData<Boolean> isCreatingAccount =
			new MutableLiveData<>(false);

	private final AccountManager accountManager;
	private final Executor ioExecutor;
	private final PasswordStrengthEstimator strengthEstimator;
	private final DozeHelper dozeHelper;

	@Inject
	SetupViewModel(Application app,
			AccountManager accountManager,
			@IoExecutor Executor ioExecutor,
			PasswordStrengthEstimator strengthEstimator,
			DozeHelper dozeHelper) {
		super(app);
		this.accountManager = accountManager;
		this.ioExecutor = ioExecutor;
		this.strengthEstimator = strengthEstimator;
		this.dozeHelper = dozeHelper;

		ioExecutor.execute(() -> {
			if (accountManager.accountExists()) {
				accountExisted = true;
				state.postEvent(CREATED);
			} else {
				state.postEvent(AUTHOR_NAME);
			}
		});
	}

	LiveEvent<State> getState() {
		return state;
	}

	LiveData<Boolean> getIsCreatingAccount() {
		return isCreatingAccount;
	}

	void setAuthorName(String authorName) {
		this.authorName = authorName;
		state.setEvent(SET_PASSWORD);
	}

	void setPassword(char[] password) {
		if (authorName == null) throw new IllegalStateException();
		if (this.password != null) {
			java.util.Arrays.fill(this.password, '\0');
		}
		this.password = password;
		createAccount();
	}

	float estimatePasswordStrength(char[] password) {
		return strengthEstimator.estimateStrength(password);
	}

	boolean needToShowDozeFragment() {
		return dozeHelper.needToShowDoNotKillMeFragment(getApplication());
	}

	void backgroundStepDone() {
		BackgroundStepSeen.mark();
		state.setEvent(CREATED);
	}

	@Nullable
	String getCreateAccountError() {
		return accountManager.getLastCreateAccountError();
	}

	private void createAccount() {
		if (accountExisted) throw new IllegalStateException();
		if (authorName == null) throw new IllegalStateException();
		if (password == null) throw new IllegalStateException();
		isCreatingAccount.setValue(true);
		char[] pw = password;
		ioExecutor.execute(() -> {
			try {
				if (accountManager.createAccount(authorName, pw)) {
					com.professor.zerion.android.torstart.TorStartScreen
							.markNewAccount();
					state.postEvent(needToShowDozeFragment()
							? DOZE : CREATED);
				} else {
					state.postEvent(FAILED);
				}
			} finally {
				java.util.Arrays.fill(pw, '\0');
				isCreatingAccount.postValue(false);
			}
		});
		password = null;
	}
}
