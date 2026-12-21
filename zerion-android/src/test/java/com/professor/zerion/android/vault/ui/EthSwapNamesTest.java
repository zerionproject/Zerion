package com.professor.zerion.android.vault.ui;

import android.text.Spanned;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthSwapNamesTest {

	private static final String BSC_USDT =
			"BSC.USDT-0X55D398326F99059FF775485246999027B3197955";
	private static final String TRON_USDT =
			"TRON.USDT-TR7NHQJEKQXGTCI8Q8ZY4PL8OTSZGJLJ6T";
	private static final String AVAX_USDC =
			"AVAX.USDC-0XB97EF9EF8734C71904D8002F8B6BC66DD9C48A6E";
	private static final String BASE_USDC =
			"BASE.USDC-0X833589FCD6EDB6E08F4C7C32D4F71B54BDA02913";
	private static final String ETH_USDC =
			"ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB48";

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static List<String> tags(String pool) {
		return EthSwapNames.tags(SwapAsset.parse(pool));
	}

	private static List<String> pools(List<SwapAsset> assets) {
		List<String> out = new ArrayList<>();
		for (SwapAsset a : assets) out.add(a.pool());
		return out;
	}

	@Test
	public void everyAssetCarriesItsNetworkAndKnownTokensTheirStandard() {
		assertEquals(Collections.singletonList("Bitcoin"),
				EthSwapNames.tags(SwapAsset.of(ThorAsset.BTC)));
		assertEquals(Collections.singletonList("Ethereum"),
				EthSwapNames.tags(SwapAsset.of(ThorAsset.ETH)));
		assertEquals(Arrays.asList("Ethereum", "ERC-20"),
				EthSwapNames.tags(SwapAsset.of(ThorAsset.DAI)));
		assertEquals(Arrays.asList("Ethereum", "ERC-20"),
				EthSwapNames.tags(SwapAsset.of(ThorAsset.USDT)));
		assertEquals(Arrays.asList("Ethereum", "ERC-20"), tags(ETH_USDC));
		assertEquals(Collections.singletonList("BNB Smart Chain"),
				tags("BSC.BNB"));
		assertEquals(Arrays.asList("BNB Smart Chain", "BEP-20"),
				tags(BSC_USDT));
		assertEquals(Collections.singletonList("Tron"), tags("TRON.TRX"));
		assertEquals(Arrays.asList("Tron", "TRC-20"), tags(TRON_USDT));
		assertEquals(Collections.singletonList("Avalanche"),
				tags("AVAX.AVAX"));
		assertEquals(Collections.singletonList("Avalanche"), tags(AVAX_USDC));
		assertEquals(Collections.singletonList("Base"), tags("BASE.ETH"));
		assertEquals(Collections.singletonList("Base"), tags(BASE_USDC));
		assertEquals(Collections.singletonList("Dogecoin"),
				tags("DOGE.DOGE"));
		assertEquals(Collections.singletonList("XRP Ledger"),
				tags("XRP.XRP"));
		assertEquals(Collections.singletonList("Solana"), tags("SOL.SOL"));
		assertEquals(Collections.singletonList(SwapChain.THOR.display),
				EthSwapNames.tags(SwapAsset.rune()));

		assertEquals("Ethereum" + EthSwapNames.GAP + "ERC-20",
				EthSwapNames.tagLine(SwapAsset.of(ThorAsset.USDT)));
		assertEquals("Bitcoin",
				EthSwapNames.tagLine(SwapAsset.of(ThorAsset.BTC)));
		assertEquals("", EthSwapNames.standard(SwapAsset.parse("BSC.BNB")));
		assertEquals("BEP-20",
				EthSwapNames.standard(SwapAsset.parse(BSC_USDT)));

		EnumSet<SwapChain> named = EnumSet.noneOf(SwapChain.class);
		for (SwapChain c : SwapChain.values()) {
			assertFalse(c.name(), c.display.isEmpty());
			if (!c.tokenStandard().isEmpty()) named.add(c);
		}
		assertEquals(EnumSet.of(SwapChain.ETH, SwapChain.BSC, SwapChain.TRON),
				named);
	}

	@Test
	public void theContractLineShowsOnlyForTokensWithoutAWalletHere() {
		for (ThorAsset own : ThorAsset.values()) {
			assertFalse(own.name(), EthSwapNames.showsId(SwapAsset.of(own)));
		}
		assertTrue(EthSwapNames.showsId(SwapAsset.parse(BSC_USDT)));
		assertEquals(ETH_USDC, ThorAsset.USDC.pool());
		assertFalse(EthSwapNames.showsId(SwapAsset.parse(ETH_USDC)));
		assertTrue(EthSwapNames.showsId(SwapAsset.parse(BASE_USDC)));
		assertTrue(EthSwapNames.showsId(SwapAsset.parse(
				"ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB49")));
		assertFalse(EthSwapNames.showsId(SwapAsset.parse("BSC.BNB")));
		assertFalse(EthSwapNames.showsId(SwapAsset.rune()));
	}

	@Test
	public void theContractLineIsShortAndStillTellsTwoContractsApart() {
		SwapAsset aave = SwapAsset.parse(
				"ETH.AAVE-0X7FC66500C84A76AD7E9C93437BFC5AC33E2DDAE9");
		assertEquals("0x7fc66500c84a76ad7e9c93437bfc5ac33e2ddae9",
				EthSwapNames.contract(aave));
		assertEquals("0x7fc6\u2026dae9", EthSwapNames.shortContract(aave));
		assertEquals(11, EthSwapNames.shortContract(aave).length());
		assertEquals("0x8335\u20262913",
				EthSwapNames.shortContract(SwapAsset.parse(BASE_USDC)));
		assertEquals("TR7NHQ\u2026LJ6T",
				EthSwapNames.shortContract(SwapAsset.parse(TRON_USDT)));
		assertEquals("TABC1234567",
				EthSwapNames.shortContract(SwapAsset.parse(
						"TRON.ABC-TABC1234567")));
		assertEquals("TABC12\u20265678",
				EthSwapNames.shortContract(SwapAsset.parse(
						"TRON.ABC-TABC12345678")));

		SwapAsset own = SwapAsset.of(ThorAsset.USDC);
		SwapAsset near = SwapAsset.parse(
				"ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB49");
		SwapAsset twin = SwapAsset.parse(
				"ETH.USDC-0XA0B800000000000000000000000000000000EB48");
		SwapAsset other = SwapAsset.parse(
				"ETH.USDC-0XA0B811111111111111111111111111111111EB48");
		SwapAsset elsewhere = SwapAsset.parse(
				"BSC.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB49");
		assertTrue(twin.supported());
		assertTrue(EthSwapNames.showsId(twin));
		assertEquals(EthSwapNames.shortContract(own),
				EthSwapNames.shortContract(twin));
		List<SwapAsset> plain = Arrays.asList(own, near, aave, elsewhere);
		assertEquals("0xa0b8\u2026eb49",
				EthSwapNames.contractLine(near, plain));
		assertEquals("0xa0b8\u2026eb49",
				EthSwapNames.contractLine(elsewhere, plain));
		assertEquals("0x7fc6\u2026dae9",
				EthSwapNames.contractLine(aave, plain));
		assertEquals("0xa0b800000000000000000000000000000000eb48",
				EthSwapNames.contractLine(twin, Arrays.asList(own, twin)));
		List<SwapAsset> pair = Arrays.asList(aave, twin, other);
		assertEquals("0xa0b800000000000000000000000000000000eb48",
				EthSwapNames.contractLine(twin, pair));
		assertEquals("0xa0b811111111111111111111111111111111eb48",
				EthSwapNames.contractLine(other, pair));
		assertEquals("0xa0b800000000000000000000000000000000eb48",
				EthSwapNames.contractLine(twin, Arrays.asList(aave, twin)));
		SwapAsset second = SwapAsset.parse(
				"ETH.AAVE-0X7FC600000000000000000000000000000000DAE9");
		assertEquals("0x7fc6\u2026dae9", EthSwapNames.contractLine(second,
				Collections.singletonList(second)));
		assertEquals("0x7fc600000000000000000000000000000000dae9",
				EthSwapNames.contractLine(second, Arrays.asList(aave, second)));
		assertEquals("0x7fc66500c84a76ad7e9c93437bfc5ac33e2ddae9",
				EthSwapNames.contractLine(aave, Arrays.asList(aave, second)));
	}

	@Test
	public void theSpokenNameSaysSymbolNetworkAndStandard() {
		FragmentActivity a = host();
		assertEquals(a.getString(R.string.eth_swap_asset_on_chain, "BTC",
				"Bitcoin"), EthSwapNames.spoken(a,
				SwapAsset.of(ThorAsset.BTC)));
		assertEquals(a.getString(R.string.eth_swap_asset_on_chain, "USDT",
				"Ethereum") + ", ERC-20", EthSwapNames.spoken(a,
				SwapAsset.of(ThorAsset.USDT)));
		assertEquals(a.getString(R.string.eth_swap_asset_on_chain, "USDT",
				"Tron") + ", TRC-20", EthSwapNames.spoken(a,
				SwapAsset.parse(TRON_USDT)));
		assertEquals(a.getString(R.string.eth_swap_asset_on_chain, "USDC",
				"Base"), EthSwapNames.spoken(a, SwapAsset.parse(BASE_USDC)));
	}

	@Test
	public void eachTagIsDrawnAsItsOwnPill() {
		FragmentActivity a = host();
		CharSequence two = EthSwapNames.tagText(a,
				SwapAsset.parse(BSC_USDT));
		assertEquals("BNB Smart Chain" + EthSwapNames.GAP + "BEP-20",
				two.toString());
		Spanned spans = (Spanned) two;
		EthSwapNames.Tag[] pills = spans.getSpans(0, two.length(),
				EthSwapNames.Tag.class);
		assertEquals(2, pills.length);
		assertEquals(0, spans.getSpanStart(pills[0]));
		assertEquals("BNB Smart Chain".length(), spans.getSpanEnd(pills[0]));
		assertEquals(two.length() - "BEP-20".length(),
				spans.getSpanStart(pills[1]));
		assertEquals(two.length(), spans.getSpanEnd(pills[1]));
		CharSequence one = EthSwapNames.tagText(a,
				SwapAsset.of(ThorAsset.BTC));
		assertEquals("Bitcoin", one.toString());
		assertEquals(1, ((Spanned) one).getSpans(0, one.length(),
				EthSwapNames.Tag.class).length);
	}

	@Test
	public void theListIsGroupedByNetworkWithWalletAssetsFirst() {
		List<SwapAsset> mixed = Arrays.asList(SwapAsset.parse(TRON_USDT),
				SwapAsset.parse("DOGE.DOGE"), SwapAsset.of(ThorAsset.USDT),
				SwapAsset.parse(BSC_USDT), SwapAsset.rune(),
				SwapAsset.parse(ETH_USDC), SwapAsset.parse("BSC.BNB"),
				SwapAsset.of(ThorAsset.ETH), SwapAsset.parse("AVAX.AVAX"),
				SwapAsset.of(ThorAsset.BTC), SwapAsset.of(ThorAsset.DAI),
				SwapAsset.parse(AVAX_USDC), SwapAsset.parse("TRON.TRX"),
				SwapAsset.parse(
						"BSC.USDT-0X1111111111111111111111111111111111111111"));
		List<EthSwapNames.Group> groups = EthSwapNames.groups(mixed);
		List<String> networks = new ArrayList<>();
		int members = 0;
		for (EthSwapNames.Group g : groups) {
			networks.add(g.network);
			members += g.assets.size();
		}
		assertEquals(Arrays.asList("Bitcoin", "Ethereum", "Avalanche",
				"BNB Smart Chain", "Dogecoin", SwapChain.THOR.display, "Tron"),
				networks);
		assertEquals(mixed.size(), members);
		assertEquals(Collections.singletonList("BTC.BTC"),
				pools(groups.get(0).assets));
		assertEquals(Arrays.asList(ThorAsset.ETH.pool(), ThorAsset.DAI.pool(),
				ThorAsset.USDT.pool(), ETH_USDC), pools(groups.get(1).assets));
		assertEquals(Arrays.asList("AVAX.AVAX", AVAX_USDC),
				pools(groups.get(2).assets));
		assertEquals(Arrays.asList("BSC.BNB",
				"BSC.USDT-0X1111111111111111111111111111111111111111",
				BSC_USDT), pools(groups.get(3).assets));
		assertEquals(Arrays.asList("TRON.TRX", TRON_USDT),
				pools(groups.get(6).assets));
		assertTrue(EthSwapNames.groups(new ArrayList<>()).isEmpty());
		assertEquals(mixed.get(0), SwapAsset.parse(TRON_USDT));
	}

	@Test
	public void theSearchFindsSymbolNetworkStandardAndContract() {
		List<SwapAsset> list = Arrays.asList(SwapAsset.of(ThorAsset.BTC),
				SwapAsset.of(ThorAsset.ETH), SwapAsset.of(ThorAsset.USDT),
				SwapAsset.parse(BSC_USDT), SwapAsset.parse("BSC.BNB"),
				SwapAsset.parse(TRON_USDT), SwapAsset.parse(AVAX_USDC));
		assertEquals(list, EthSwapScreens.filter(list, "  "));
		assertEquals(Arrays.asList(ThorAsset.USDT.pool(), BSC_USDT, TRON_USDT),
				pools(EthSwapScreens.filter(list, "usdt")));
		assertEquals(Collections.singletonList(BSC_USDT),
				pools(EthSwapScreens.filter(list, "bep-20")));
		assertEquals(Collections.singletonList(ThorAsset.USDT.pool()),
				pools(EthSwapScreens.filter(list, "ERC-20")));
		assertEquals(Collections.singletonList(TRON_USDT),
				pools(EthSwapScreens.filter(list, " trc ")));
		assertEquals(Arrays.asList(BSC_USDT, "BSC.BNB"),
				pools(EthSwapScreens.filter(list, "smart chain")));
		assertEquals(Collections.singletonList(AVAX_USDC),
				pools(EthSwapScreens.filter(list, "0xb97ef9ef")));
		assertEquals(Arrays.asList(ThorAsset.ETH.pool(),
				ThorAsset.USDT.pool()),
				pools(EthSwapScreens.filter(list, "ethereum")));
		assertTrue(EthSwapScreens.filter(list, "monero").isEmpty());
	}
}
