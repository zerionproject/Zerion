package com.professor.zerion.android.vault.ui;

import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.briarproject.nullsafety.NotNullByDefault;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
final class WalletTxView {

	enum Tone {
		PLAIN,
		GOOD,
		WARN,
		BAD
	}

	enum Group {
		PENDING,
		HISTORY
	}

	enum Action {
		VIEW_ON_MEMPOOL,
		STOP_WAITING,
		SPEED_UP,
		CANCEL_SEND
	}

	enum Party {
		NONE,
		FROM,
		TO
	}

	static final class Address {

		final String shown;
		final String copied;

		Address(String shown, String copied) {
			this.shown = shown;
			this.copied = copied;
		}
	}

	final WalletCoin coin;
	final String key;
	final boolean received;
	final String headline;
	final String spoken;
	final String pill;
	final Tone pillTone;
	final String date;
	final long dateBlock;
	final String amount;
	final String fee;
	final List<String> txids;
	final String txidNote;
	final String status;
	final Tone statusTone;
	@Nullable
	final String confirmations;
	@Nullable
	final String block;
	final Party party;
	final List<Address> addresses;
	@Nullable
	final String total;
	final List<String> notes;
	final Set<Action> actions;
	final Group group;
	final String listStatus;
	final String listId;

	private WalletTxView(Builder b) {
		coin = b.coin;
		key = b.key;
		received = b.received;
		headline = b.headline;
		spoken = b.spoken.isEmpty() ? b.headline : b.spoken;
		pill = b.pill;
		pillTone = b.pillTone;
		date = b.date;
		dateBlock = b.dateBlock;
		amount = b.amount;
		fee = b.fee;
		txids = Collections.unmodifiableList(new ArrayList<>(b.txids));
		txidNote = b.txidNote;
		status = b.status;
		statusTone = b.statusTone;
		confirmations = b.confirmations;
		block = b.block;
		party = b.addresses.isEmpty() ? Party.NONE : b.party;
		addresses = Collections.unmodifiableList(new ArrayList<>(b.addresses));
		total = b.total;
		notes = Collections.unmodifiableList(new ArrayList<>(b.notes));
		actions = b.actions.isEmpty() ? Collections.emptySet()
				: Collections.unmodifiableSet(EnumSet.copyOf(b.actions));
		group = b.group;
		listStatus = b.listStatus;
		listId = b.listId;
	}

	boolean pending() {
		return group == Group.PENDING;
	}

	boolean sameAs(@Nullable WalletTxView o) {
		if (o == null) return false;
		if (addresses.size() != o.addresses.size()) return false;
		for (int i = 0; i < addresses.size(); i++) {
			if (!addresses.get(i).shown.equals(o.addresses.get(i).shown)
					|| !addresses.get(i).copied.equals(
					o.addresses.get(i).copied)) {
				return false;
			}
		}
		return coin == o.coin && key.equals(o.key) && received == o.received
				&& headline.equals(o.headline) && spoken.equals(o.spoken)
				&& pill.equals(o.pill) && pillTone == o.pillTone
				&& date.equals(o.date) && dateBlock == o.dateBlock
				&& amount.equals(o.amount) && fee.equals(o.fee)
				&& txids.equals(o.txids) && txidNote.equals(o.txidNote)
				&& status.equals(o.status) && statusTone == o.statusTone
				&& Objects.equals(confirmations, o.confirmations)
				&& Objects.equals(block, o.block) && party == o.party
				&& Objects.equals(total, o.total) && notes.equals(o.notes)
				&& actions.equals(o.actions) && group == o.group
				&& listStatus.equals(o.listStatus) && listId.equals(o.listId);
	}

	static String dateTime(long ms) {
		return DateFormat.getDateTimeInstance(DateFormat.MEDIUM,
				DateFormat.SHORT).format(new Date(ms));
	}

	static String shortId(String id) {
		return WalletTxId.shorten(id);
	}

	static final class Builder {

		private final WalletCoin coin;
		private final String key;
		private boolean received;
		private String headline = "";
		private String spoken = "";
		private String pill = "";
		private Tone pillTone = Tone.PLAIN;
		private String date = "";
		private long dateBlock = -1L;
		private String amount = "";
		private String fee = "";
		private final List<String> txids = new ArrayList<>();
		private String txidNote = "";
		private String status = "";
		private Tone statusTone = Tone.PLAIN;
		@Nullable
		private String confirmations;
		@Nullable
		private String block;
		private Party party = Party.NONE;
		private final List<Address> addresses = new ArrayList<>();
		@Nullable
		private String total;
		private final List<String> notes = new ArrayList<>();
		private final Set<Action> actions = EnumSet.noneOf(Action.class);
		private Group group = Group.HISTORY;
		private String listStatus = "";
		private String listId = "";

		Builder(WalletCoin coin, String key) {
			this.coin = coin;
			this.key = key;
		}

		Builder received(boolean in) {
			received = in;
			return this;
		}

		Builder headline(String text) {
			headline = text;
			return this;
		}

		Builder spoken(String text) {
			spoken = text;
			return this;
		}

		Builder state(Group in, String listText, String pillText,
				String statusText, Tone tone) {
			group = in;
			listStatus = listText;
			pill = pillText;
			pillTone = tone;
			status = statusText;
			statusTone = tone;
			return this;
		}

		Builder date(String text) {
			date = text;
			return this;
		}

		Builder dateBlock(long number) {
			dateBlock = number;
			return this;
		}

		Builder amount(String text) {
			amount = text;
			return this;
		}

		Builder fee(String text) {
			fee = text;
			return this;
		}

		Builder txid(String id) {
			if (!WalletTxId.valid(coin, id) || txids.contains(id)) return this;
			txids.add(id);
			if (listId.isEmpty()) listId = shortId(id);
			return this;
		}

		Builder txidNote(String text) {
			txidNote = text;
			return this;
		}

		Builder confirmations(@Nullable String text) {
			confirmations = text;
			return this;
		}

		Builder block(@Nullable String text) {
			block = text;
			return this;
		}

		Builder address(Party side, String shown, String copied) {
			party = side;
			addresses.add(new Address(shown, copied));
			return this;
		}

		Builder total(@Nullable String text) {
			total = text;
			return this;
		}

		Builder note(String text) {
			notes.add(text);
			return this;
		}

		Builder action(Action a) {
			actions.add(a);
			return this;
		}

		WalletTxView build() {
			return new WalletTxView(this);
		}
	}
}
