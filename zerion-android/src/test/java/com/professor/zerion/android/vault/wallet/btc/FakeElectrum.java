package com.professor.zerion.android.vault.wallet.btc;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class FakeElectrum implements ElectrumRpc {

	final Map<String, List<ElectrumClient.HistItem>> history = new HashMap<>();
	final Map<String, List<ElectrumClient.Utxo>> unspent = new HashMap<>();
	final Map<String, String> txs = new HashMap<>();
	final List<String> broadcasts = new ArrayList<>();
	int tip = 800000;
	int getHistoryCalls = 0;
	double feeBtcPerKb = 0.0002;

	void resetCounters() {
		getHistoryCalls = 0;
	}
	boolean rejectBroadcast = false;
	IOException broadcastError = null;
	boolean returnWrongTxid = false;

	String lastBroadcastTxid() {
		return new org.bitcoinj.core.Transaction(BtcKeys.PARAMS,
				org.bitcoinj.core.Utils.HEX.decode(
						broadcasts.get(broadcasts.size() - 1)))
				.getTxId().toString();
	}

	void addUtxo(String scriptHash, String txid, int vout, long value) {
		history.computeIfAbsent(scriptHash, k -> new ArrayList<>())
				.add(new ElectrumClient.HistItem(txid, tip - 3));
		unspent.computeIfAbsent(scriptHash, k -> new ArrayList<>())
				.add(new ElectrumClient.Utxo(txid, vout, tip - 3, value));
	}

	private int payments;

	String addPayment(String address, long value) {
		return paid(address, value, true);
	}

	String addPaidHistory(String address) {
		return paid(address, 10_000L, false);
	}

	private String paid(String address, long value, boolean unspentToo) {
		org.bitcoinj.core.Transaction t = new org.bitcoinj.core.Transaction(
				BtcKeys.PARAMS);
		t.addOutput(org.bitcoinj.core.Coin.valueOf(value),
				org.bitcoinj.core.Address.fromString(BtcKeys.PARAMS, address));
		byte[] from = new byte[32];
		payments++;
		from[0] = (byte) payments;
		from[1] = (byte) (payments >> 8);
		from[31] = 2;
		t.addInput(new org.bitcoinj.core.TransactionInput(BtcKeys.PARAMS, t,
				new byte[0], new org.bitcoinj.core.TransactionOutPoint(
				BtcKeys.PARAMS, 0, org.bitcoinj.core.Sha256Hash.wrap(from))));
		String id = t.getTxId().toString();
		txs.put(id, org.bitcoinj.core.Utils.HEX.encode(t.bitcoinSerialize()));
		String sh = BtcKeys.scriptHashOfBytes(
				t.getOutput(0).getScriptBytes());
		history.computeIfAbsent(sh, k -> new ArrayList<>())
				.add(new ElectrumClient.HistItem(id, tip - 3));
		if (unspentToo) {
			unspent.computeIfAbsent(sh, k -> new ArrayList<>())
					.add(new ElectrumClient.Utxo(id, 0, tip - 3, value));
		}
		return id;
	}

	void addHistoryOnly(String scriptHash, String txid) {
		history.computeIfAbsent(scriptHash, k -> new ArrayList<>())
				.add(new ElectrumClient.HistItem(txid, tip - 3));
	}

	@Override
	public int blockHeight() {
		return tip;
	}

	String rawHistoryReply;
	final java.util.Set<String> failUnspent = new java.util.HashSet<>();
	final java.util.Set<String> failHistory = new java.util.HashSet<>();

	@Override
	public List<ElectrumClient.HistItem> getHistory(String scriptHash)
			throws IOException {
		getHistoryCalls++;
		if (failHistory.contains(scriptHash)) {
			throw new IOException("connection reset");
		}
		if (rawHistoryReply != null) {
			return ElectrumClient.parseHistory(rawHistoryReply);
		}
		List<ElectrumClient.HistItem> h = history.get(scriptHash);
		return h == null ? new ArrayList<>() : new ArrayList<>(h);
	}

	@Override
	public List<ElectrumClient.Utxo> listUnspent(String scriptHash)
			throws IOException {
		if (failUnspent.contains(scriptHash)) {
			throw new IOException("connection reset");
		}
		List<ElectrumClient.Utxo> u = unspent.get(scriptHash);
		List<ElectrumClient.Utxo> out = new ArrayList<>();
		if (u == null) return out;
		for (ElectrumClient.Utxo x : u) {
			if (!mempoolSpent.contains(x.txHash + ":" + x.txPos)) out.add(x);
		}
		return out;
	}

	boolean transportErrorOnGetTransaction = false;
	boolean refuseLookups = false;
	String rejectReason = "min relay fee not met";
	String missingAnswer = null;
	boolean mempool = false;
	boolean serverLike = false;

	void applyLikeServer(String rawHex) {
		org.bitcoinj.core.Transaction t = new org.bitcoinj.core.Transaction(
				BtcKeys.PARAMS, org.bitcoinj.core.Utils.HEX.decode(rawHex));
		String txid = t.getTxId().toString();
		txs.put(txid, rawHex);
		for (org.bitcoinj.core.TransactionInput in : t.getInputs()) {
			String op = in.getOutpoint().getHash().toString() + ":"
					+ in.getOutpoint().getIndex();
			for (Map.Entry<String, List<ElectrumClient.Utxo>> e
					: unspent.entrySet()) {
				if (e.getValue().removeIf(u -> (u.txHash + ":" + u.txPos)
						.equals(op))) {
					history.computeIfAbsent(e.getKey(), k -> new ArrayList<>())
							.add(new ElectrumClient.HistItem(txid, 0));
				}
			}
		}
		List<org.bitcoinj.core.TransactionOutput> outs = t.getOutputs();
		for (int i = 0; i < outs.size(); i++) {
			org.bitcoinj.core.TransactionOutput o = outs.get(i);
			if (org.bitcoinj.script.ScriptPattern.isOpReturn(o.getScriptPubKey())) {
				continue;
			}
			String sh = BtcKeys.scriptHashOfBytes(o.getScriptBytes());
			history.computeIfAbsent(sh, k -> new ArrayList<>())
					.add(new ElectrumClient.HistItem(txid, 0));
			unspent.computeIfAbsent(sh, k -> new ArrayList<>())
					.add(new ElectrumClient.Utxo(txid, i, 0, o.getValue().value));
		}
	}

	void confirm(String txid, int height) {
		for (List<ElectrumClient.HistItem> list : history.values()) {
			for (int i = 0; i < list.size(); i++) {
				if (list.get(i).txHash.equals(txid)) {
					list.set(i, new ElectrumClient.HistItem(txid, height));
				}
			}
		}
		for (List<ElectrumClient.Utxo> list : unspent.values()) {
			for (int i = 0; i < list.size(); i++) {
				ElectrumClient.Utxo u = list.get(i);
				if (u.txHash.equals(txid)) {
					list.set(i, new ElectrumClient.Utxo(txid, u.txPos, height,
							u.value));
				}
			}
		}
	}
	final java.util.Set<String> mempoolSpent = new java.util.HashSet<>();

	void addMempoolTx(String rawHex) {
		org.bitcoinj.core.Transaction t = new org.bitcoinj.core.Transaction(
				BtcKeys.PARAMS, org.bitcoinj.core.Utils.HEX.decode(rawHex));
		for (org.bitcoinj.core.TransactionInput in : t.getInputs()) {
			mempoolSpent.add(in.getOutpoint().getHash().toString() + ":"
					+ in.getOutpoint().getIndex());
		}
		txs.put(t.getTxId().toString(), rawHex);
	}

	void dropFromMempool(String txid) {
		String raw = txs.remove(txid);
		if (raw == null) return;
		org.bitcoinj.core.Transaction t = new org.bitcoinj.core.Transaction(
				BtcKeys.PARAMS, org.bitcoinj.core.Utils.HEX.decode(raw));
		for (org.bitcoinj.core.TransactionInput in : t.getInputs()) {
			mempoolSpent.remove(in.getOutpoint().getHash().toString() + ":"
					+ in.getOutpoint().getIndex());
		}
	}

	static ElectrumClient.TxNotFoundException notFound() {
		return new ElectrumClient.TxNotFoundException(
				new ElectrumClient.ServerRejectedException("refused", -5L,
						"No such mempool or blockchain transaction. Use "
								+ "gettransaction for wallet transactions."));
	}

	@Override
	public String getTransaction(String txid) throws IOException {
		if (transportErrorOnGetTransaction) {
			throw new IOException("connection reset");
		}
		if (refuseLookups) {
			throw new ElectrumClient.ServerRejectedException("refused", 1L,
					"excessive resource usage");
		}
		String t = txs.get(txid);
		if (t == null) {
			if (missingAnswer != null) {
				Object err = StrictJson.object(StrictJson.parse(
						"{\"error\":" + missingAnswer + "}")).get("error");
				ElectrumClient.ServerRejectedException r =
						ElectrumClient.rejection(err);
				if (ElectrumClient.isNotFound(r)) {
					throw new ElectrumClient.TxNotFoundException(r);
				}
				throw r;
			}
			throw notFound();
		}
		return t;
	}

	RuntimeException broadcastUnreadable;
	boolean broadcastOverflows;

	@Override
	public String broadcast(String rawHex) throws IOException {
		broadcasts.add(rawHex);
		if (broadcastUnreadable != null) {
			throw broadcastUnreadable;
		}
		if (broadcastOverflows) {
			throw new StackOverflowError();
		}
		if (broadcastError != null) {
			throw broadcastError;
		}
		if (rejectBroadcast) {
			throw new ElectrumClient.BroadcastRejectedException(rejectReason);
		}
		if (mempool) {
			addMempoolTx(rawHex);
		}
		if (serverLike) {
			applyLikeServer(rawHex);
		}
		if (returnWrongTxid) {
			return "2222222222222222222222222222222222222222"
					+ "222222222222222222222222";
		}
		return new org.bitcoinj.core.Transaction(BtcKeys.PARAMS,
				org.bitcoinj.core.Utils.HEX.decode(rawHex))
				.getTxId().toString();
	}

	final Map<Integer, Long> blockTimes = new HashMap<>();
	final List<Integer> blockTimeCalls = new ArrayList<>();

	@Override
	public long blockTime(int height) throws IOException {
		blockTimeCalls.add(height);
		Long seconds = blockTimes.get(height);
		if (seconds == null) throw new IOException("no header");
		return seconds;
	}

	@Override
	public double estimateFeeBtcPerKb(int blocks) {
		return feeBtcPerKb;
	}

	@Override
	public void close() {
	}

	static final class RecordingFactory implements ElectrumRpc.Factory {
		final FakeElectrum backend;
		String lastHost;
		int lastPort;
		int lastSocksPort;
		String lastIsolationTag;
		int opens = 0;
		final List<String> tags = new ArrayList<>();
		final List<ElectrumEndpoint> endpoints = new ArrayList<>();

		RecordingFactory(FakeElectrum backend) {
			this.backend = backend;
		}

		@Override
		public ElectrumRpc open(ElectrumEndpoint endpoint, int socksPort,
				String isolationTag) {
			this.lastHost = endpoint.host;
			this.lastPort = endpoint.port;
			this.lastSocksPort = socksPort;
			this.lastIsolationTag = isolationTag;
			this.opens++;
			this.tags.add(isolationTag);
			this.endpoints.add(endpoint);
			return backend;
		}
	}
}
