package com.professor.zerion.android.vault.ui;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;

import org.junit.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class EthSwapPreviewerTest {

	private static final SwapAsset USDT = SwapAsset.of(ThorAsset.USDT);
	private static final SwapAsset DOGE = SwapAsset.parse("DOGE.DOGE");

	private static final class Rig implements EthSwapPreviewer.Clock,
			EthSwapPreviewer.Source {
		final List<Runnable> tasks = new ArrayList<>();
		final List<Long> due = new ArrayList<>();
		final List<EthSwapPreviewer.Key> asked = new ArrayList<>();
		long now;
		long ticket = 40L;
		boolean silent;
		boolean front = true;
		int changes;
		int forgotten;
		final EthSwapPreviewer previewer =
				new EthSwapPreviewer(this, this, () -> changes++);

		@Override
		public void later(Runnable task, long delayMs) {
			tasks.add(task);
			due.add(now + delayMs);
		}

		@Override
		public void forget(Runnable task) {
			int at = tasks.indexOf(task);
			if (at < 0) return;
			tasks.remove(at);
			due.remove(at);
			forgotten++;
		}

		@Override
		public long ask(EthSwapPreviewer.Key key) {
			asked.add(key);
			return silent ? EthSwapPreviewer.NONE : ++ticket;
		}

		@Override
		public boolean inFront() {
			return front;
		}

		void pass(long ms) {
			now += ms;
			for (int i = 0; i < tasks.size(); ) {
				if (due.get(i) <= now) {
					Runnable task = tasks.remove(i);
					due.remove(i);
					task.run();
				} else {
					i++;
				}
			}
		}
	}

	private static EthSwapPreviewer.Key key(String amount) {
		return new EthSwapPreviewer.Key(ThorAsset.ETH, USDT,
				new BigInteger(amount));
	}

	private static ThorSwapService.Preview answer(EthSwapPreviewer.Key k,
			String out1e8) {
		return new ThorSwapService.Preview(k.from, k.to, k.amount,
				k.amount, new BigInteger(out1e8),
				new BigInteger("150000000"), 630L, BigInteger.valueOf(1000L));
	}

	@Test
	public void aPriceIsAskedOnlyAfterThePauseAndOnlyForTheLastInput() {
		Rig rig = new Rig();
		EthSwapPreviewer p = rig.previewer;
		assertEquals(700L, EthSwapPreviewer.DELAY_MS);
		assertEquals(EthSwapPreviewer.State.IDLE, p.state());
		p.want(null);
		assertEquals(0, rig.changes);

		p.want(key("100"));
		assertEquals(EthSwapPreviewer.State.WAITING, p.state());
		assertEquals(1, rig.changes);
		rig.pass(699L);
		assertTrue(rig.asked.isEmpty());

		p.want(key("200"));
		assertEquals(1, rig.forgotten);
		rig.pass(699L);
		assertTrue(rig.asked.isEmpty());
		rig.pass(1L);
		assertEquals(Collections.singletonList(key("200")), rig.asked);
		assertEquals(EthSwapPreviewer.State.WAITING, p.state());
		assertNull(p.answer());

		p.want(key("200"));
		rig.pass(5_000L);
		assertEquals(1, rig.asked.size());

		ThorSwapService.Preview got = answer(key("200"), "59800000000");
		assertTrue(p.answered(rig.ticket, got, 0));
		assertEquals(EthSwapPreviewer.State.READY, p.state());
		assertSame(got, p.answer());
		assertEquals(0, p.error());

		p.want(key("200"));
		rig.pass(5_000L);
		assertEquals(1, rig.asked.size());
		assertSame(got, p.answer());
	}

	@Test
	public void anAnswerForAnOlderInputIsIgnored() {
		Rig rig = new Rig();
		EthSwapPreviewer p = rig.previewer;
		p.want(key("100"));
		rig.pass(700L);
		long first = rig.ticket;
		p.want(key("300"));
		assertEquals(EthSwapPreviewer.State.WAITING, p.state());
		int before = rig.changes;
		assertFalse(p.answered(first, answer(key("100"), "29900000000"), 0));
		assertEquals(before, rig.changes);
		assertEquals(EthSwapPreviewer.State.WAITING, p.state());
		assertNull(p.answer());

		rig.pass(700L);
		long second = rig.ticket;
		assertTrue(second != first);
		assertFalse(p.answered(first, answer(key("300"), "1"), 0));
		assertFalse(p.answered(first, null, R.string.eth_error_generic));
		assertEquals(EthSwapPreviewer.State.WAITING, p.state());
		ThorSwapService.Preview got = answer(key("300"), "89700000000");
		assertTrue(p.answered(second, got, 0));
		assertSame(got, p.answer());
		assertFalse(p.answered(second, answer(key("300"), "5"), 0));
		assertSame(got, p.answer());
	}

	@Test
	public void anAnswerBeforeTheQuestionWasSentIsIgnored() {
		Rig rig = new Rig();
		EthSwapPreviewer p = rig.previewer;
		p.want(key("100"));
		assertFalse(p.answered(EthSwapPreviewer.NONE,
				answer(key("100"), "29900000000"), 0));
		assertFalse(p.answered(rig.ticket + 1,
				answer(key("100"), "29900000000"), 0));
		assertEquals(EthSwapPreviewer.State.WAITING, p.state());
	}

	@Test
	public void aRefusalOrAnAnswerForOtherInputShowsAsFailureAndCanBeRetried() {
		Rig rig = new Rig();
		EthSwapPreviewer p = rig.previewer;
		p.retry();
		assertTrue(rig.tasks.isEmpty());
		p.want(key("100"));
		rig.pass(700L);
		p.retry();
		assertEquals(1, rig.asked.size());
		assertTrue(p.answered(rig.ticket, null,
				R.string.eth_swap_error_paused));
		assertEquals(EthSwapPreviewer.State.FAILED, p.state());
		assertEquals(R.string.eth_swap_error_paused, p.error());
		assertNull(p.answer());

		p.want(key("100"));
		rig.pass(5_000L);
		assertEquals(1, rig.asked.size());
		assertEquals(EthSwapPreviewer.State.FAILED, p.state());

		p.retry();
		assertEquals(EthSwapPreviewer.State.WAITING, p.state());
		assertEquals(0, p.error());
		rig.pass(700L);
		assertEquals(Arrays.asList(key("100"), key("100")), rig.asked);
		assertTrue(p.answered(rig.ticket, null, 0));
		assertEquals(R.string.eth_error_generic, p.error());

		p.retry();
		rig.pass(700L);
		assertTrue(p.answered(rig.ticket, answer(key("999"), "1"), 0));
		assertEquals(EthSwapPreviewer.State.FAILED, p.state());
		assertNull(p.answer());
		p.retry();
		rig.pass(700L);
		assertTrue(p.answered(rig.ticket, new ThorSwapService.Preview(
				ThorAsset.ETH, DOGE, new BigInteger("100"), BigInteger.ONE,
				BigInteger.TEN, BigInteger.ONE, 0L, BigInteger.ZERO), 0));
		assertEquals(EthSwapPreviewer.State.FAILED, p.state());
		p.retry();
		rig.pass(700L);
		ThorSwapService.Preview got = answer(key("100"), "29900000000");
		assertTrue(p.answered(rig.ticket, got, 0));
		assertSame(got, p.answer());
		p.retry();
		assertEquals(EthSwapPreviewer.State.READY, p.state());
	}

	@Test
	public void clearingTheInputDropsThePriceAndWhatWasOnItsWay() {
		Rig rig = new Rig();
		EthSwapPreviewer p = rig.previewer;
		p.want(key("100"));
		p.want(null);
		assertEquals(EthSwapPreviewer.State.IDLE, p.state());
		assertTrue(rig.tasks.isEmpty());
		rig.pass(5_000L);
		assertTrue(rig.asked.isEmpty());

		p.want(key("100"));
		rig.pass(700L);
		long sent = rig.ticket;
		p.want(null);
		assertEquals(EthSwapPreviewer.State.IDLE, p.state());
		assertFalse(p.answered(sent, answer(key("100"), "29900000000"), 0));
		assertNull(p.answer());

		p.want(key("100"));
		rig.pass(700L);
		assertTrue(p.answered(rig.ticket, answer(key("100"), "29900000000"),
				0));
		assertNotNull(p.answer());
		int before = rig.changes;
		p.want(null);
		assertEquals(before + 1, rig.changes);
		assertNull(p.answer());
		assertEquals(EthSwapPreviewer.State.IDLE, p.state());
	}

	@Test
	public void aSourceThatAsksNothingLeavesNoWaitingState() {
		Rig rig = new Rig();
		rig.silent = true;
		EthSwapPreviewer p = rig.previewer;
		p.want(key("100"));
		assertEquals(EthSwapPreviewer.State.WAITING, p.state());
		int before = rig.changes;
		rig.pass(700L);
		assertEquals(1, rig.asked.size());
		assertEquals(EthSwapPreviewer.State.IDLE, p.state());
		assertEquals(before + 1, rig.changes);
		assertFalse(p.answered(EthSwapPreviewer.NONE,
				answer(key("100"), "29900000000"), 0));
		rig.silent = false;
		p.want(key("101"));
		rig.pass(700L);
		assertEquals(2, rig.asked.size());
		assertEquals(EthSwapPreviewer.State.WAITING, p.state());
	}

	@Test
	public void afterTheFormClosesNothingIsAskedOrTaken() {
		Rig rig = new Rig();
		EthSwapPreviewer p = rig.previewer;
		p.want(key("100"));
		p.close();
		assertTrue(rig.tasks.isEmpty());
		assertEquals(EthSwapPreviewer.State.IDLE, p.state());
		rig.pass(5_000L);
		assertTrue(rig.asked.isEmpty());
		p.want(key("200"));
		p.retry();
		rig.pass(5_000L);
		assertTrue(rig.asked.isEmpty());
		assertEquals(EthSwapPreviewer.State.IDLE, p.state());

		Rig sent = new Rig();
		sent.previewer.want(key("100"));
		sent.pass(700L);
		sent.previewer.close();
		int before = sent.changes;
		assertFalse(sent.previewer.answered(sent.ticket,
				answer(key("100"), "29900000000"), 0));
		assertEquals(before, sent.changes);
		assertNull(sent.previewer.answer());
	}

	@Test
	public void thePriceIsReadAgainEveryThirtySecondsForTheSameInput() {
		Rig rig = new Rig();
		EthSwapPreviewer p = rig.previewer;
		assertEquals(30_000L, EthSwapPreviewer.REFRESH_MS);
		p.want(key("100"));
		rig.pass(700L);
		rig.pass(120_000L);
		assertEquals(1, rig.asked.size());
		ThorSwapService.Preview first = answer(key("100"), "29900000000");
		assertTrue(p.answered(rig.ticket, first, 0));
		rig.pass(29_999L);
		assertEquals(1, rig.asked.size());
		int before = rig.changes;
		rig.pass(1L);
		assertEquals(Arrays.asList(key("100"), key("100")), rig.asked);
		assertEquals(EthSwapPreviewer.State.READY, p.state());
		assertSame(first, p.answer());
		assertEquals(before, rig.changes);
		assertFalse(p.refreshOwed());

		rig.pass(120_000L);
		assertEquals(2, rig.asked.size());
		assertFalse(p.answered(rig.ticket - 1,
				answer(key("100"), "1"), 0));
		assertSame(first, p.answer());
		ThorSwapService.Preview second = answer(key("100"), "29700000000");
		assertTrue(p.answered(rig.ticket, second, 0));
		assertSame(second, p.answer());
		assertEquals(before + 1, rig.changes);

		rig.pass(30_000L);
		assertEquals(3, rig.asked.size());
		assertTrue(p.answered(rig.ticket, null,
				R.string.eth_swap_error_paused));
		assertEquals(EthSwapPreviewer.State.FAILED, p.state());
		assertNull(p.answer());
		rig.pass(30_000L);
		assertEquals(4, rig.asked.size());
		assertEquals(EthSwapPreviewer.State.FAILED, p.state());
		assertTrue(p.answered(rig.ticket, second, 0));
		assertEquals(EthSwapPreviewer.State.READY, p.state());
		assertEquals(0, p.error());

		p.want(key("200"));
		assertEquals(1, rig.tasks.size());
		rig.pass(700L);
		assertEquals(key("200"), rig.asked.get(4));
		rig.pass(120_000L);
		assertEquals(5, rig.asked.size());
		assertTrue(p.answered(rig.ticket, answer(key("200"), "59700000000"),
				0));
		p.want(null);
		assertTrue(rig.tasks.isEmpty());
		rig.pass(120_000L);
		assertEquals(5, rig.asked.size());

		p.want(key("300"));
		rig.pass(700L);
		assertTrue(p.answered(rig.ticket, answer(key("300"), "89700000000"),
				0));
		p.close();
		assertTrue(rig.tasks.isEmpty());
		rig.pass(120_000L);
		assertEquals(6, rig.asked.size());
	}

	@Test
	public void nothingIsReadAgainWhileTheFormIsNotInFront() {
		Rig rig = new Rig();
		EthSwapPreviewer p = rig.previewer;
		p.want(key("100"));
		rig.pass(700L);
		ThorSwapService.Preview first = answer(key("100"), "29900000000");
		assertTrue(p.answered(rig.ticket, first, 0));
		p.cameToFront();
		assertEquals(1, rig.asked.size());

		rig.front = false;
		rig.pass(30_000L);
		assertEquals(1, rig.asked.size());
		assertTrue(p.refreshOwed());
		assertTrue(rig.tasks.isEmpty());
		rig.pass(600_000L);
		assertEquals(1, rig.asked.size());
		assertSame(first, p.answer());
		p.cameToFront();
		assertEquals(1, rig.asked.size());

		rig.front = true;
		int before = rig.changes;
		p.cameToFront();
		assertEquals(Arrays.asList(key("100"), key("100")), rig.asked);
		assertFalse(p.refreshOwed());
		assertEquals(EthSwapPreviewer.State.WAITING, p.state());
		assertNull(p.answer());
		assertEquals(before + 1, rig.changes);
		p.cameToFront();
		assertEquals(2, rig.asked.size());
		ThorSwapService.Preview second = answer(key("100"), "29700000000");
		assertTrue(p.answered(rig.ticket, second, 0));
		assertSame(second, p.answer());
		rig.pass(30_000L);
		assertEquals(3, rig.asked.size());

		Rig gone = new Rig();
		gone.previewer.want(key("100"));
		gone.pass(700L);
		assertTrue(gone.previewer.answered(gone.ticket,
				answer(key("100"), "29900000000"), 0));
		gone.silent = true;
		gone.pass(30_000L);
		assertEquals(2, gone.asked.size());
		assertEquals(EthSwapPreviewer.State.IDLE, gone.previewer.state());
		assertNull(gone.previewer.answer());
		assertTrue(gone.tasks.isEmpty());

		Rig left = new Rig();
		left.previewer.want(key("100"));
		left.pass(700L);
		assertTrue(left.previewer.answered(left.ticket,
				answer(key("100"), "29900000000"), 0));
		left.front = false;
		left.pass(30_000L);
		left.previewer.close();
		left.front = true;
		left.previewer.cameToFront();
		assertEquals(1, left.asked.size());
	}

	private static BigInteger minimumFor(ThorAsset from, String min1e8) {
		SwapAsset to = SwapAsset.of(from == ThorAsset.ETH ? ThorAsset.BTC
				: ThorAsset.ETH);
		return EthSwapPreviewer.shownMinimum(ThorSwapService.Preview.tooSmall(
				from, to, BigInteger.ZERO, BigInteger.ZERO,
				new BigInteger(min1e8)));
	}

	@Test
	public void anAmountThatIsTooSmallCarriesTheMinimumOnlyWhenItIsKnown() {
		BigInteger paid = new BigInteger("1000000000000000");
		ThorSwapService.Preview known = ThorSwapService.Preview.tooSmall(
				ThorAsset.ETH, USDT, paid, ThorAsset.ETH.to1e8(paid),
				new BigInteger("183601"));
		assertTrue(known.tooSmall);
		assertTrue(known.belowMinimum());
		assertEquals(new BigInteger("1836010000000000"),
				EthSwapPreviewer.shownMinimum(known));
		assertNull(EthSwapPreviewer.shownMinimum(
				ThorSwapService.Preview.tooSmall(ThorAsset.ETH, USDT, paid,
						ThorAsset.ETH.to1e8(paid), BigInteger.ZERO)));
		assertNull(EthSwapPreviewer.shownMinimum(
				ThorSwapService.Preview.tooSmall(ThorAsset.ETH, USDT, paid,
						ThorAsset.ETH.to1e8(paid), new BigInteger("100000"))));
		assertNull(EthSwapPreviewer.shownMinimum(new ThorSwapService.Preview(
				ThorAsset.ETH, USDT, paid, ThorAsset.ETH.to1e8(paid),
				BigInteger.TEN, BigInteger.ONE, 0L, BigInteger.ZERO)));
		ThorSwapService.Preview under = new ThorSwapService.Preview(
				ThorAsset.ETH, USDT, paid, ThorAsset.ETH.to1e8(paid),
				BigInteger.TEN, BigInteger.ONE, 0L, new BigInteger("183601"));
		assertFalse(under.tooSmall);
		assertEquals(new BigInteger("1836010000000000"),
				EthSwapPreviewer.shownMinimum(under));
		assertEquals(new BigInteger("1234568"), minimumFor(ThorAsset.USDT,
				"123456789"));
		assertEquals(new BigInteger("1234567"), minimumFor(ThorAsset.USDT,
				"123456700"));
		assertEquals(new BigInteger("1234568"), minimumFor(ThorAsset.USDC,
				"123456701"));
		assertEquals(BigInteger.ONE, minimumFor(ThorAsset.USDT, "50"));
		assertEquals(new BigInteger("123456789"), minimumFor(ThorAsset.BTC,
				"123456789"));
		assertEquals(new BigInteger("1234567890000000000"), minimumFor(
				ThorAsset.DAI, "123456789"));
		for (ThorAsset from : ThorAsset.values()) {
			BigInteger shown = minimumFor(from, "123456789");
			assertTrue(from.name(), from.to1e8(shown).compareTo(
					new BigInteger("123456789")) >= 0);
		}

		Rig rig = new Rig();
		rig.previewer.want(new EthSwapPreviewer.Key(ThorAsset.ETH, USDT,
				paid));
		rig.pass(700L);
		assertTrue(rig.previewer.answered(rig.ticket, known, 0));
		assertEquals(EthSwapPreviewer.State.READY, rig.previewer.state());
		assertSame(known, rig.previewer.answer());
	}

	@Test
	public void aKeyIsTheAssetPairAndTheAmount() {
		assertEquals(key("100"), key("100"));
		assertEquals(key("100").hashCode(), key("100").hashCode());
		assertFalse(key("100").equals(key("101")));
		assertFalse(key("100").equals(new EthSwapPreviewer.Key(ThorAsset.DAI,
				USDT, new BigInteger("100"))));
		assertFalse(key("100").equals(new EthSwapPreviewer.Key(ThorAsset.ETH,
				DOGE, new BigInteger("100"))));
		assertFalse(key("100").equals("100"));
		assertTrue(key("100").answers(answer(key("100"), "5")));
		assertFalse(key("100").answers(answer(key("101"), "5")));
	}

	@Test
	public void theRateIsWhatOneUnitBuysCutToSixDigits() {
		assertEquals("2990.61", EthSwapPreviewer.rate(
				new BigInteger("20000000"), new BigInteger("59812345678")));
		assertEquals("0.000000334379", EthSwapPreviewer.rate(
				new BigInteger("59812345678"), new BigInteger("20000")));
		assertEquals("1", EthSwapPreviewer.rate(BigInteger.TEN,
				BigInteger.TEN));
		assertEquals("30000", EthSwapPreviewer.rate(BigInteger.ONE,
				new BigInteger("30000")));
		assertEquals("1234560", EthSwapPreviewer.rate(BigInteger.ONE,
				new BigInteger("1234567")));
		assertEquals("0", EthSwapPreviewer.rate(BigInteger.ZERO,
				BigInteger.TEN));
		assertEquals("0", EthSwapPreviewer.rate(BigInteger.TEN,
				BigInteger.ZERO));
	}

	@Test
	public void theTimeIsRoundedUpToWholeMinutes() {
		assertEquals(0L, EthSwapPreviewer.minutes(0L));
		assertEquals(0L, EthSwapPreviewer.minutes(-5L));
		assertEquals(1L, EthSwapPreviewer.minutes(1L));
		assertEquals(1L, EthSwapPreviewer.minutes(60L));
		assertEquals(2L, EthSwapPreviewer.minutes(61L));
		assertEquals(11L, EthSwapPreviewer.minutes(630L));
	}

	@Test
	public void theValueComesFromAPriceTheWalletHoldsOrFromWhatIsPaid() {
		ThorSwapService.Preview p = new ThorSwapService.Preview(ThorAsset.ETH,
				USDT, new BigInteger("200000000000000000"),
				new BigInteger("20000000"), new BigInteger("59700000000"),
				new BigInteger("300000000"), 630L, BigInteger.ZERO);
		assertEquals(0, new BigDecimal("298.5").compareTo(
				EthSwapPreviewer.value(p, new BigDecimal("0.5"),
						new BigDecimal("3000"))));
		BigDecimal derived = EthSwapPreviewer.value(p, null,
				new BigDecimal("3000"));
		assertNotNull(derived);
		assertEquals(0, new BigDecimal("597").compareTo(derived));
		assertEquals(0, new BigDecimal("597").compareTo(
				EthSwapPreviewer.value(p, BigDecimal.ZERO,
						new BigDecimal("3000"))));
		assertNull(EthSwapPreviewer.value(p, null, null));
		assertNull(EthSwapPreviewer.value(p, null, BigDecimal.ZERO));
		ThorSwapService.Preview noFee = new ThorSwapService.Preview(
				ThorAsset.ETH, DOGE, new BigInteger("200000000000000000"),
				new BigInteger("20000000"), new BigInteger("59700000000"),
				BigInteger.ZERO, 630L, BigInteger.ZERO);
		assertNull(EthSwapPreviewer.value(noFee, null,
				new BigDecimal("3000")));
	}
}
