package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class EthUnconsumedNoncesTest {

	private static int last(List<Integer> counts) {
		assertFalse(counts.isEmpty());
		return counts.get(counts.size() - 1);
	}

	@Test
	public void theEngineHandsItsUnconsumedNonceCountToTheSource()
			throws Exception {
		EthFixture f = new EthFixture();
		f.prepareEth();
		assertEquals(0, last(f.source.unconsumed));
		f.sendEth();
		assertEquals(1, f.journal().unconsumedNonces());
		f.prepareEth();
		assertEquals(1, last(f.source.unconsumed));
		f.source.unconsumed.clear();
		f.wallet.poll();
		assertEquals(1, last(f.source.unconsumed));
	}
}
