package org.zerionproject.app.introduction;

import org.junit.Test;
import org.zerionproject.app.introduction.IntroductionTestNet.Party;
import org.zerionproject.core.api.client.ClientHelper;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.pcs.MlKemProvider;
import org.zerionproject.core.api.data.MetadataEncoder;
import org.zerionproject.core.api.data.MetadataParser;
import org.zerionproject.core.api.identity.AuthorFactory;
import org.zerionproject.core.test.BrambleTestCase;

import javax.inject.Inject;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.app.introduction.IntroduceeState.START;
import static org.zerionproject.app.introduction.MessageType.ABORT;
import static org.zerionproject.app.introduction.MessageType.ACTIVATE;

public class IntroductionClockSkewTest extends BrambleTestCase {

	private static final long HOUR = 60 * 60 * 1000L;

	@Inject
	ClientHelper clientHelper;
	@Inject
	CryptoComponent cryptoComponent;
	@Inject
	MlKemProvider mlKemProvider;
	@Inject
	AuthorFactory authorFactory;
	@Inject
	MetadataEncoder metadataEncoder;
	@Inject
	MetadataParser metadataParser;

	private final MessageEncoder messageEncoder;
	private final MessageParser messageParser;

	public IntroductionClockSkewTest() {
		IntroductionIntegrationTestComponent component =
				DaggerIntroductionIntegrationTestComponent.builder().build();
		IntroductionIntegrationTestComponent.Helper
				.injectEagerSingletons(component);
		component.inject(this);
		messageEncoder = component.getMessageEncoder();
		messageParser = component.getMessageParser();
	}

	@Test
	public void anIntroducerWhoseClockIsAnHourFastStillCompletes()
			throws Exception {
		for (boolean aliceFirst : new boolean[] {true, false}) {
			IntroductionTestNet net = net(HOUR);
			net.introduceAndAccept(aliceFirst ? net.alice() : net.bob());
			assertCompleted(net);
		}
	}

	@Test
	public void anIntroducerWhoseClockIsAnHourSlowStillCompletes()
			throws Exception {
		for (boolean aliceFirst : new boolean[] {true, false}) {
			IntroductionTestNet net = net(-HOUR);
			net.introduceAndAccept(aliceFirst ? net.alice() : net.bob());
			assertCompleted(net);
		}
	}

	private IntroductionTestNet net(long introducerAhead) {
		IntroductionTestNet net = new IntroductionTestNet(clientHelper,
				cryptoComponent, mlKemProvider, authorFactory,
				metadataEncoder, metadataParser, messageEncoder,
				messageParser);
		net.setIntroducerAhead(introducerAhead);
		return net;
	}

	private static void assertCompleted(IntroductionTestNet net)
			throws Exception {
		for (Party p : net.parties()) {
			assertEquals(1, p.contactRoots.size());
			assertEquals(1, p.activations);
			assertEquals(1, p.sent(ACTIVATE).size());
			assertTrue(p.sent(ABORT).isEmpty());
			assertTrue(p.received(ABORT).isEmpty());
			IntroduceeSession s = p.session();
			assertNotNull(s);
			assertEquals(START, s.getState());
		}
		assertArrayEquals(net.alice().contactRoots.get(0),
				net.bob().contactRoots.get(0));
		assertEquals(IntroducerState.START,
				net.introducerSession().getState());
	}
}
