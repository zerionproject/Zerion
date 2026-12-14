package com.professor.zerion.android.introduction;

import android.content.Context;
import android.util.AttributeSet;

import com.professor.zerion.R;
import com.professor.zerion.android.view.TextInputView;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.annotation.Nullable;

import androidx.annotation.UiThread;

@UiThread
@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class IntroductionInputView extends TextInputView {

	public IntroductionInputView(Context context) {
		this(context, null);
	}

	public IntroductionInputView(Context context,
			@Nullable AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public IntroductionInputView(Context context,
			@Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	@Override
	protected int getLayout() {
		return R.layout.cl_introduction_input;
	}
}
