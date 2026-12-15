package com.professor.zerion.android.torstart;

import com.professor.zerion.android.navdrawer.ConnectionChip;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.plugin.Plugin;

import javax.annotation.Nullable;
import javax.annotation.concurrent.Immutable;

@Immutable
@NotNullByDefault
final class TorStartSteps {

	enum Step {WAITING, ACTIVE, DONE}

	enum Notice {NONE, NO_INTERNET, CLOCK, ENTRY_FAILING}

	static final int NO_PERCENT = -1;

	final Step start;
	final Step circuit;
	final Step publish;
	final int percent;
	final int progress;
	final Notice notice;
	final boolean allowed;

	private TorStartSteps(Step start, Step circuit, Step publish, int percent,
			int progress, Notice notice, boolean allowed) {
		this.start = start;
		this.circuit = circuit;
		this.publish = publish;
		this.percent = percent;
		this.progress = progress;
		this.notice = notice;
		this.allowed = allowed;
	}

	boolean published() {
		return publish == Step.DONE;
	}

	static TorStartSteps of(@Nullable ConnectionChip.State chip,
			@Nullable Plugin.State tor, int bootstrapPercent,
			boolean entryFailing) {
		int p = Math.max(0, Math.min(100, bootstrapPercent));
		boolean running = tor == Plugin.State.ENABLING
				|| tor == Plugin.State.ACTIVE
				|| tor == Plugin.State.INACTIVE || p > 0;
		boolean circuitDone = tor == Plugin.State.ACTIVE;
		boolean published = circuitDone && !entryFailing
				&& chip == ConnectionChip.State.CONNECTED;
		Step start = running ? Step.DONE : Step.ACTIVE;
		Step circuit = circuitDone ? Step.DONE
				: running ? Step.ACTIVE : Step.WAITING;
		Step publish = published ? Step.DONE
				: circuitDone ? Step.ACTIVE : Step.WAITING;
		int percent = circuit == Step.ACTIVE && p > 0 ? p : NO_PERCENT;
		int progress;
		if (published) progress = 100;
		else if (circuitDone) progress = 200 / 3;
		else if (running) progress = (100 + p) / 3;
		else progress = 0;
		Notice notice;
		if (chip == ConnectionChip.State.CLOCK) notice = Notice.CLOCK;
		else if (chip == ConnectionChip.State.NO_INTERNET) {
			notice = Notice.NO_INTERNET;
		} else if (circuitDone && entryFailing) notice = Notice.ENTRY_FAILING;
		else notice = Notice.NONE;
		return new TorStartSteps(start, circuit, publish, percent, progress,
				notice, TorStartRules.allowed(chip));
	}
}
