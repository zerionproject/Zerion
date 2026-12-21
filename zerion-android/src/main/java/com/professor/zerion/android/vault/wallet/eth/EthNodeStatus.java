package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthNodeStatus {

	public static final class Line {

		public final EthEndpoint endpoint;
		public final EthEndpointConfig.Health.State state;

		public Line(EthEndpoint endpoint,
				EthEndpointConfig.Health.State state) {
			this.endpoint = endpoint;
			this.state = state;
		}
	}

	public final List<Line> reads;
	@Nullable
	public final Line send;
	public final int answering;
	public final int builtIn;
	public final boolean allChecked;
	public final boolean ownNode;
	public final boolean ownNodeAlone;

	public EthNodeStatus(List<Line> reads, @Nullable Line send, int answering,
			int builtIn, boolean allChecked, boolean ownNode,
			boolean ownNodeAlone) {
		this.reads = Collections.unmodifiableList(new ArrayList<>(reads));
		this.send = send;
		this.answering = answering;
		this.builtIn = builtIn;
		this.allChecked = allChecked;
		this.ownNode = ownNode;
		this.ownNodeAlone = ownNodeAlone;
	}
}
