package com.professor.zerion.android.conversation;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.professor.zerion.R;
import com.professor.zerion.android.attachment.AttachmentItem;
import com.professor.zerion.android.attachment.AttachmentItemsForTests;
import com.professor.zerion.android.attachment.AttachmentKinds;
import com.professor.zerion.android.conversation.glide.Radii;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.selection.SelectionBarTest;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.zerionproject.app.api.attachment.AttachmentReader;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;
import static org.zerionproject.core.test.TestUtils.getRandomId;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class DocumentRowTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final long SIZE = 1_258_291L;

	@After
	public void tearDown() {
		Glide.tearDown();
	}

	private static Context ctx() {
		return new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
				R.style.ZerionTheme_NoActionBar);
	}

	private static AttachmentItem item(String type, String extension) {
		return AttachmentItemsForTests.available(new AttachmentHeader(
				new GroupId(getRandomId()), new MessageId(getRandomId()),
				type), extension);
	}

	private static View bound(AttachmentItem item, long storedSize,
			boolean single) throws Exception {
		AppCompatActivity host = Robolectric.buildActivity(
				SelectionBarTest.Probe.class).setup().get();
		ViewGroup bubble = new ViewGroup(host) {
			@Override
			protected void onLayout(boolean changed, int l, int t, int r,
					int b) {
			}
		};
		host.setContentView(bubble);
		View v = LayoutInflater.from(host).inflate(R.layout.list_item_image,
				bubble, false);
		v.setLayoutParams(new StaggeredGridLayoutManager.LayoutParams(100,
				100));
		bubble.addView(v);
		AttachmentReader reader = mock(AttachmentReader.class);
		when(reader.getStoredSize(any(AttachmentHeader.class)))
				.thenReturn(storedSize);
		ImageViewHolder h = new ImageViewHolder(v, 100,
				new MessageId(getRandomId()), reader, Runnable::run,
				Runnable::run);
		h.bind(item, new Radii(0, 0, 0, 0), single, false);
		shadowOf(android.os.Looper.getMainLooper()).idle();
		return v;
	}

	private static String line(View v) {
		return ((TextView) v.findViewById(R.id.chDocLine)).getText()
				.toString();
	}

	@Test
	public void aDocumentIsARowWithItsKindAndSize() throws Exception {
		View v = bound(item("application/pdf", "pdf"), SIZE, true);

		assertEquals(View.VISIBLE,
				v.findViewById(R.id.chDocRow).getVisibility());
		assertEquals(View.INVISIBLE,
				v.findViewById(R.id.imageView).getVisibility());
		String expected = AttachmentKinds.describe(ctx(), "application/pdf",
				SIZE);
		assertTrue(expected, expected.startsWith("PDF document, "));
		assertEquals(expected, line(v));
		assertEquals(expected, String.valueOf(
				v.findViewById(R.id.chDocRow).getContentDescription()));
		ImageView icon = v.findViewById(R.id.chDocIcon);
		assertEquals(R.drawable.ic_pdf,
				shadowOf(icon.getDrawable()).getCreatedFromResId());
	}

	@Test
	public void withoutAKnownSizeTheRowSaysTheKindOnly() throws Exception {
		View v = bound(item("text/plain", "txt"), 0L, true);
		assertEquals("Text document", line(v));
		ImageView icon = v.findViewById(R.id.chDocIcon);
		assertEquals(R.drawable.ic_document,
				shadowOf(icon.getDrawable()).getCreatedFromResId());
	}

	@Test
	public void theRowIsWiderThanItIsTallAndFillsTheBubbleNextToOthers()
			throws Exception {
		View alone = bound(item("application/pdf", "pdf"), SIZE, true);
		StaggeredGridLayoutManager.LayoutParams one =
				(StaggeredGridLayoutManager.LayoutParams)
						alone.getLayoutParams();
		assertEquals(ImageViewHolder.documentRowWidth(alone, 100), one.width);
		assertEquals(ImageViewHolder.documentRowHeight(alone), one.height);
		assertFalse(one.isFullSpan());

		View among = bound(item("application/pdf", "pdf"), SIZE, false);
		StaggeredGridLayoutManager.LayoutParams many =
				(StaggeredGridLayoutManager.LayoutParams)
						among.getLayoutParams();
		assertEquals(200, many.width);
		assertTrue(many.isFullSpan());
	}

	@Test
	public void aPictureStaysAPicture() throws Exception {
		View v = bound(item("image/jpeg", "jpg"), SIZE, true);
		assertEquals(View.GONE, v.findViewById(R.id.chDocRow).getVisibility());
		assertEquals(View.VISIBLE,
				v.findViewById(R.id.imageView).getVisibility());
	}

	@Test
	public void aRecycledTileShowsThePictureAgain() throws Exception {
		View v = LayoutInflater.from(ctx()).inflate(R.layout.list_item_image,
				new FrameLayout(ctx()), false);
		v.setLayoutParams(new StaggeredGridLayoutManager.LayoutParams(100,
				100));
		ImageViewHolder h = new ImageViewHolder(v, 100,
				new MessageId(getRandomId()));
		h.bind(item("application/pdf", "pdf"), new Radii(0, 0, 0, 0), true,
				false);
		assertEquals(View.VISIBLE,
				v.findViewById(R.id.chDocRow).getVisibility());
		h.bind(AttachmentItemsForTests.missing(new AttachmentHeader(
				new GroupId(getRandomId()), new MessageId(getRandomId()),
				"image/jpeg")), new Radii(0, 0, 0, 0), true, false);
		assertEquals(View.GONE, v.findViewById(R.id.chDocRow).getVisibility());
		assertEquals(View.VISIBLE,
				v.findViewById(R.id.imageView).getVisibility());
	}
}
