package com.professor.zerion.android.decoy;

import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class DecoyCalculatorKeysTest {

	static {
		TestAndroidKeyStore.register();
	}

	private ActivityController<DecoyCalculatorActivity> controller;
	private DecoyCalculatorActivity calculator;

	@Before
	public void setUp() {
		controller = Robolectric.buildActivity(DecoyCalculatorActivity.class);
		controller.create().start().resume();
		calculator = controller.get();
	}

	@After
	public void tearDown() {
		controller.pause().stop().destroy();
	}

	private void press(int... keys) {
		for (int key : keys) calculator.findViewById(key).performClick();
	}

	private String typed() {
		return new String(calculator.typedSoFar());
	}

	private String display() {
		return ((TextView) calculator.findViewById(R.id.decoyDisplay))
				.getText().toString();
	}

	private String expression() {
		return ((TextView) calculator.findViewById(R.id.decoyExpression))
				.getText().toString();
	}

	@Test
	public void theTypedSequenceIsTheKeysInOrder() {
		press(R.id.btn1, R.id.btn2, R.id.btnAdd, R.id.btn3, R.id.btnDot,
				R.id.btn4, R.id.btnMul, R.id.btn5, R.id.btnSub, R.id.btn6,
				R.id.btnDiv, R.id.btn7, R.id.btn8, R.id.btn9, R.id.btn0);
		assertEquals("12+3.4*5-6/7890", typed());
	}

	@Test
	public void aSecondOperatorReplacesTheFirstInTheSequence() {
		press(R.id.btn4, R.id.btnAdd, R.id.btnMul, R.id.btn2);
		assertEquals("4*2", typed());
	}

	@Test
	public void deleteAndClearShortenTheSequence() {
		press(R.id.btn1, R.id.btn2, R.id.btn3, R.id.btnDel);
		assertEquals("12", typed());
		press(R.id.btnClear);
		assertEquals("", typed());
		assertEquals("0", display());
	}

	@Test
	public void percentIsNotPartOfTheSequence() {
		press(R.id.btn5, R.id.btn0, R.id.btnPercent);
		assertEquals("50", typed());
		assertEquals("0.5", display());
	}

	@Test
	public void theSignKeyIsNotPartOfTheSequence() {
		press(R.id.btn1, R.id.btn2, R.id.btnSign, R.id.btn3);
		assertEquals("123", typed());
		assertEquals("\u2212123", display());
		press(R.id.btnSign);
		assertEquals("123", typed());
		assertEquals("123", display());
	}

	@Test
	public void theSignKeyDoesNothingOnAnEmptyLine() {
		press(R.id.btnSign);
		assertEquals("", typed());
		assertEquals("0", display());
	}

	@Test
	public void equalsEmptiesTheSequenceAndStartsNothingForAWrongCode() {
		press(R.id.btn1, R.id.btn2, R.id.btn8, R.id.btnMul, R.id.btn4,
				R.id.btnEq);
		assertEquals("", typed());
		assertEquals("512", display());
		assertEquals("128 \u00d7 4", expression());
		assertNull(shadowOf(calculator).getNextStartedActivity());
		assertFalse(calculator.isFinishing());
	}

	@Test
	public void theExpressionLineGoesWithTheNextKey() {
		press(R.id.btn9, R.id.btnSub, R.id.btn4, R.id.btnEq);
		assertEquals("9 \u2212 4", expression());
		assertEquals("5", display());
		press(R.id.btn1);
		assertEquals("", expression());
		assertEquals("51", display());
	}

	@Test
	public void theExpressionLineIsGoneAfterLeavingTheScreen() {
		press(R.id.btn9, R.id.btnSub, R.id.btn4, R.id.btnEq);
		assertEquals("9 \u2212 4", expression());
		controller.pause();
		assertEquals("", expression());
		controller.resume();
		assertEquals("", expression());
		assertEquals("5", display());
	}

	@Test
	public void aNegativeNumberIsCalculated() {
		press(R.id.btn5, R.id.btnSub, R.id.btn3, R.id.btnSign);
		assertEquals("5 \u2212 \u22123", display());
		press(R.id.btnEq);
		assertEquals("8", display());
	}

	@Test
	public void deletingANegativeNumberTakesItsSignAlong() {
		press(R.id.btn7, R.id.btnSign);
		assertEquals("\u22127", display());
		press(R.id.btnDel);
		assertEquals("0", display());
		assertEquals("", typed());
	}

	@Test
	public void theSignIsFlippedOnTheLastNumberOnly() {
		assertEquals("", DecoyCalculatorActivity.toggleSign(""));
		assertEquals("-5", DecoyCalculatorActivity.toggleSign("5"));
		assertEquals("5", DecoyCalculatorActivity.toggleSign("-5"));
		assertEquals("2*-3", DecoyCalculatorActivity.toggleSign("2*3"));
		assertEquals("2*3", DecoyCalculatorActivity.toggleSign("2*-3"));
		assertEquals("5--3", DecoyCalculatorActivity.toggleSign("5-3"));
		assertEquals("5-3", DecoyCalculatorActivity.toggleSign("5--3"));
		assertEquals("5+", DecoyCalculatorActivity.toggleSign("5+"));
	}

	@Test
	public void everyKeyIsAtLeastATouchTargetAndNeverTallerThanWide() {
		assertEquals(0, DecoyCalculatorActivity.keyHeight(0, 48, 90));
		assertEquals(72, DecoyCalculatorActivity.keyHeight(72, 48, 90));
		assertEquals(90, DecoyCalculatorActivity.keyHeight(150, 48, 90));
		assertEquals(48, DecoyCalculatorActivity.keyHeight(30, 48, 90));
	}

	@Test
	public void theCalculatorShowsNoAppName() {
		ViewGroup root = calculator.findViewById(android.R.id.content);
		assertFalse(textsOf(root).toLowerCase(java.util.Locale.ROOT)
				.contains("zerion"));
		assertTrue(textsOf(root).contains("="));
	}

	private static String textsOf(android.view.View v) {
		StringBuilder out = new StringBuilder();
		if (v instanceof TextView) {
			out.append(((TextView) v).getText()).append('\n');
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				out.append(textsOf(g.getChildAt(i)));
			}
		}
		return out.toString();
	}
}
