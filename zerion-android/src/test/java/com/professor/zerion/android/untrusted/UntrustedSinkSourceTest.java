package com.professor.zerion.android.untrusted;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class UntrustedSinkSourceTest {

	private static final String SOURCES = "src/main/java";
	private static final String[] OTHER_SOURCES = {"debug", "release",
			"screenshotDebug"};
	private static final String CHECKPOINT =
			"com/professor/zerion/android/untrusted/";

	private static final String DECODE = "decodes an image";
	private static final String FRAMES = "takes a frame from a video";
	private static final String HANDOFF = "hands a file to another app";
	private static final String LINKS = "turns text into links";
	private static final String PICTURES = "feeds the image library";
	private static final String HOSTS = "renders a host in another alphabet";
	private static final String PLAYBACK = "plays or parses media";
	private static final String OWN_MEDIA = "decodes the user's own media";

	private static final Map<String, List<Pattern>> SINKS = sinks();

	private static final Map<String, Set<String>> OWN_CONTENT = ownContent();

	private static final Set<String> MEDIA_FRAMEWORK = mediaFramework();

	private static final Set<String> OWN_MEDIA_CALLERS = ownMediaCallers();

	private static Map<String, List<Pattern>> sinks() {
		Map<String, List<Pattern>> m = new LinkedHashMap<>();
		m.put(DECODE, patterns(
				"BitmapFactory\\.decode",
				"ImageDecoder\\.(createSource|decodeBitmap|decodeDrawable)",
				word("BitmapRegionDecoder"),
				"Drawable\\.createFrom",
				"Movie\\.decode",
				"ThumbnailUtils\\.",
				"\\.loadThumbnail\\(",
				"(?<!super)\\.setImageURI\\(",
				"SafeImageDecoder\\.(decode|decodeFromStream|probeBounds)\\(",
				"import static android\\.graphics\\.(BitmapFactory|ImageDecoder"
						+ "|BitmapRegionDecoder|Movie)\\.",
				"import static android\\.graphics\\.drawable\\.Drawable\\.",
				"import static android\\.media\\.ThumbnailUtils\\."));
		m.put(FRAMES, patterns(word("MediaMetadataRetriever")));
		m.put(HANDOFF, patterns(
				"new Intent\\((android\\.content\\.)?(Intent\\.)?ACTION_VIEW",
				"setAction\\((android\\.content\\.)?(Intent\\.)?ACTION_VIEW",
				"setDataAndType\\(",
				"FileProvider\\.getUriForFile",
				word("EXTRA_STREAM"),
				word("ACTION_SEND_MULTIPLE"),
				"ClipData\\.new(Raw)?Uri",
				word("ClipData") + "\\.Item\\(",
				"grantUriPermission\\(",
				"Intent\\.parseUri",
				"\"android\\.intent\\.action\\.VIEW\"",
				"\\.(setStream|addStream)\\("));
		m.put(LINKS, patterns("Linkify\\.", word("URLSpan"), "fromHtml\\("));
		m.put(PICTURES, patterns(word("RequestManager"), word("GlideApp"),
				word("RequestBuilder")));
		m.put(HOSTS, patterns("IDN\\.toUnicode"));
		m.put(PLAYBACK, patterns(word("MediaPlayer"), word("ExoPlayer"),
				word("MediaExtractor"), word("MediaCodec"), word("PdfRenderer"),
				word("VideoView"), word("MediaMuxer")));
		m.put(OWN_MEDIA, patterns(word("OwnMedia") + "\\.\\w+\\(",
				"import static com\\.professor\\.zerion\\.android\\.attachment"
						+ "\\.OwnMedia\\."));
		return m;
	}

	private static Set<String> mediaFramework() {
		Set<String> s = new TreeSet<>();
		for (String file : new String[] {
				"conversation/VoiceMessageViewHolder.java",
				"grouptr/voice/GroupTrVoicePlayer.java",
				"conversation/VideoPlayerActivity.java",
				"conversation/voice/OpusDecoder.java",
				"conversation/voice/OpusEncoder.java",
				"conversation/voice/VideoDecoder.java",
				"conversation/voice/VideoEncoder.java",
				"vault/utils/MetadataStripper.java",
				"attachment/PdfFlattenService.java",
				"vault/ui/VaultDocumentViewerFragment.java"}) {
			s.add("com/professor/zerion/android/" + file);
		}
		return s;
	}

	private static Set<String> ownMediaCallers() {
		Set<String> s = new TreeSet<>();
		for (String file : new String[] {
				"conversation/ConversationActivity.java",
				"grouptr/GroupTrConversationActivity.java",
				"channel/ChannelFeedActivity.java",
				"sticker/StickerImporter.java",
				"vault/utils/MetadataStripper.java"}) {
			s.add("com/professor/zerion/android/" + file);
		}
		return s;
	}

	private static Map<String, Set<String>> ownContent() {
		Map<String, Set<String>> m = new TreeMap<>();
		own(m, "attachment/OwnMedia.java", DECODE, FRAMES, HANDOFF);
		own(m, "attachment/media/ImageCompressorImpl.java", DECODE);
		own(m, "attachment/media/ImageHelperImpl.java", DECODE);
		own(m, "attachment/media/VideoThumbnailExtractor.java", FRAMES);
		own(m, "attachment/CleanFileActivity.java", HANDOFF);
		own(m, "sticker/StickerImporter.java", DECODE);
		own(m, "sticker/MyStickersAdapter.java", DECODE);
		own(m, "vault/ui/adapters/VaultGalleryAdapter.java", DECODE);
		own(m, "vault/ui/VaultGalleryFragment.java", DECODE, HANDOFF);
		own(m, "vault/ui/VaultDocumentsFragment.java", HANDOFF);
		own(m, "settings/SettingsFragment.java", PICTURES);
		return m;
	}

	private static void own(Map<String, Set<String>> m, String file,
			String... sinks) {
		m.put("com/professor/zerion/android/" + file,
				new HashSet<>(Arrays.asList(sinks)));
	}

	private static String word(String name) {
		return "(?<![\\w$])" + name + "(?![\\w$])";
	}

	static String flat(String text) {
		return text.replaceAll("\\s+", " ")
				.replaceAll(" ?([.,;(){}\\[\\]<>=]) ?", "$1");
	}

	private static List<Pattern> patterns(String... regexes) {
		List<Pattern> out = new ArrayList<>();
		for (String r : regexes) out.add(Pattern.compile(r));
		return out;
	}

	private static Map<String, String> sources() throws IOException {
		File root = new File(SOURCES);
		assertTrue(root.getAbsolutePath(), root.isDirectory());
		Map<String, String> out = new TreeMap<>();
		read(root, "", out);
		assertTrue("scanned only " + out.size() + " files", out.size() > 500);
		int main = out.size();
		for (String set : OTHER_SOURCES) {
			File other = new File("src/" + set + "/java");
			if (other.isDirectory()) read(other, set + ":", out);
		}
		assertTrue("the debug and release sources were not scanned",
				out.size() > main);
		return out;
	}

	private static void read(File root, String prefix,
			Map<String, String> out) throws IOException {
		List<Path> paths = new ArrayList<>();
		try (Stream<Path> walk = Files.walk(root.toPath())) {
			walk.filter(Files::isRegularFile)
					.filter(p -> p.toString().endsWith(".java"))
					.forEach(paths::add);
		}
		for (Path p : paths) {
			String name = prefix + root.toPath().relativize(p).toString()
					.replace(File.separatorChar, '/');
			String text = new String(Files.readAllBytes(p),
					StandardCharsets.UTF_8);
			out.put(name, flat(text));
		}
	}

	private static Set<String> sinksIn(String flat) {
		Set<String> found = new HashSet<>();
		for (Map.Entry<String, List<Pattern>> sink : SINKS.entrySet()) {
			for (Pattern p : sink.getValue()) {
				if (p.matcher(flat).find()) {
					found.add(sink.getKey());
					break;
				}
			}
		}
		if (loadsIntoTheImageLibrary(flat)) found.add(PICTURES);
		if (usesTheImageLibrary(flat) && LOAD.matcher(flat).find()) {
			found.add(PICTURES);
		}
		return found;
	}

	private static final Pattern LOAD = Pattern.compile("\\)\\.load\\(");

	private static final Pattern IMAGE_LIBRARY = Pattern.compile(
			"com\\.bumptech\\.glide|" + word("Glide") + "|"
					+ word("RequestBuilder") + "|Untrusted\\.picture\\(");

	private static boolean usesTheImageLibrary(String flat) {
		return IMAGE_LIBRARY.matcher(flat).find();
	}

	private static final Pattern GLIDE_WITH = Pattern.compile("Glide\\.with\\(");

	private static boolean loadsIntoTheImageLibrary(String flat) {
		Matcher m = GLIDE_WITH.matcher(flat);
		while (m.find()) {
			int depth = 1;
			int i = m.end();
			while (i < flat.length() && depth > 0) {
				char c = flat.charAt(i++);
				if (c == '(') depth++;
				else if (c == ')') depth--;
			}
			if (flat.startsWith(".load(", i)
					|| flat.startsWith(".download(", i)
					|| (flat.startsWith(".as", i) && i + 3 < flat.length()
					&& Character.isUpperCase(flat.charAt(i + 3)))) {
				return true;
			}
		}
		return false;
	}

	@Test
	public void noFileOutsideTheCheckpointReachesASinkOnItsOwn()
			throws IOException {
		List<String> problems = new ArrayList<>();
		for (Map.Entry<String, String> e : sources().entrySet()) {
			String file = e.getKey();
			if (file.startsWith(CHECKPOINT)) continue;
			Set<String> allowed = new HashSet<>(OWN_CONTENT.containsKey(file)
					? OWN_CONTENT.get(file) : Collections.emptySet());
			if (MEDIA_FRAMEWORK.contains(file)) allowed.add(PLAYBACK);
			if (OWN_MEDIA_CALLERS.contains(file)) allowed.add(OWN_MEDIA);
			for (String sink : sinksIn(e.getValue())) {
				if (!allowed.contains(sink)) {
					problems.add(file + " " + sink
							+ " outside com.professor.zerion.android"
							+ ".untrusted");
				}
			}
		}
		assertEquals(String.join("\n", problems), 0, problems.size());
	}

	@Test
	public void everyExceptionIsStillNeeded() throws IOException {
		Map<String, String> sources = sources();
		List<String> problems = new ArrayList<>();
		for (Map.Entry<String, Set<String>> e : OWN_CONTENT.entrySet()) {
			String flat = sources.get(e.getKey());
			if (flat == null) {
				problems.add(e.getKey() + " no longer exists");
				continue;
			}
			Set<String> found = sinksIn(flat);
			for (String sink : e.getValue()) {
				if (!found.contains(sink)) {
					problems.add(e.getKey() + " no longer " + sink);
				}
			}
		}
		check(sources, MEDIA_FRAMEWORK, PLAYBACK, problems);
		check(sources, OWN_MEDIA_CALLERS, OWN_MEDIA, problems);
		assertEquals(String.join("\n", problems), 0, problems.size());
	}

	private static void check(Map<String, String> sources, Set<String> files,
			String sink, List<String> problems) {
		for (String file : files) {
			String flat = sources.get(file);
			if (flat == null) problems.add(file + " no longer exists");
			else if (!sinksIn(flat).contains(sink)) {
				problems.add(file + " no longer " + sink);
			}
		}
	}

	@Test
	public void theScanSeesTheSinksInsideTheCheckpoint() throws IOException {
		Set<String> seen = new HashSet<>();
		for (Map.Entry<String, String> e : sources().entrySet()) {
			if (e.getKey().startsWith(CHECKPOINT)) {
				seen.addAll(sinksIn(e.getValue()));
			}
		}
		for (String sink : new String[] {DECODE, FRAMES, HANDOFF, LINKS,
				PICTURES}) {
			assertTrue(sink, seen.contains(sink));
		}
		assertTrue(loadsIntoTheImageLibrary(flat(
				"x = Glide.with(view.getContext())\n\t\t.load(uri);")));
		assertTrue(loadsIntoTheImageLibrary(flat("Glide.with(f) .asBitmap()")));
		assertTrue(!loadsIntoTheImageLibrary(flat("Glide.with(v).clear(v);")));
		assertTrue(sinksIn(flat("Intent i = new Intent(\n\t\tIntent.ACTION_VIEW, u);"))
				.contains(HANDOFF));
		assertTrue(sinksIn(flat("android.graphics.BitmapFactory\n\t.decodeStream(in);"))
				.contains(DECODE));
		assertTrue(!sinksIn(flat("ContactRequestManager m;")).contains(PICTURES));
		assertTrue(sinksIn(flat("import com.bumptech.glide.Glide;\n"
				+ "Untrusted.picture(m, h)\n\t.load(other).into(v);"))
				.contains(PICTURES));
		assertTrue(!sinksIn(flat("import com.bumptech.glide.Glide;\n"
				+ "ks.load(null);")).contains(PICTURES));
		assertTrue(sinksIn(flat("RequestBuilder<Drawable> b = x;"))
				.contains(PICTURES));
		assertTrue(sinksIn(flat("import static android.graphics.BitmapFactory"
				+ ".decodeStream;")).contains(DECODE));
		assertTrue(sinksIn(flat("i.setClipData(new ClipData(d, t,\n\tnew "
				+ "ClipData.Item(uri)));")).contains(HANDOFF));
		assertTrue(sinksIn(flat("new Intent(\"android.intent.action.VIEW\")"))
				.contains(HANDOFF));
		assertTrue(sinksIn(flat("new IntentBuilder(a).setStream(uri)"))
				.contains(HANDOFF));
		assertTrue(sinksIn(flat("MediaPlayer p = new MediaPlayer();"))
				.contains(PLAYBACK));
		assertTrue(sinksIn(flat("new ExoPlayer.Builder(c).build()"))
				.contains(PLAYBACK));
		assertTrue(sinksIn(flat("OwnMedia\n\t.decodePicked(bytes, 10)"))
				.contains(OWN_MEDIA));
	}

	@Test
	public void noLayoutTurnsTextIntoLinks() throws IOException {
		File res = new File("src/main/res");
		assertTrue(res.isDirectory());
		List<String> problems = new ArrayList<>();
		Pattern autoLink = Pattern.compile("autoLink=\"([^\"]*)\"");
		List<Path> layouts = new ArrayList<>();
		try (Stream<Path> walk = Files.walk(res.toPath())) {
			walk.filter(Files::isRegularFile)
					.filter(p -> p.toString().endsWith(".xml"))
					.forEach(layouts::add);
		}
		for (Path p : layouts) {
			String text = new String(Files.readAllBytes(p),
					StandardCharsets.UTF_8);
			Matcher m = autoLink.matcher(text);
			while (m.find()) {
				if (!m.group(1).equals("none")) {
					problems.add(p + " autoLink=" + m.group(1));
				}
			}
		}
		assertEquals(String.join("\n", problems), 0, problems.size());
	}
}
