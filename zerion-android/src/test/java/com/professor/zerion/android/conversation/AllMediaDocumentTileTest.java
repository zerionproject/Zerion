package com.professor.zerion.android.conversation;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.test.TestUtils.getRandomId;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class AllMediaDocumentTileTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static Context ctx() {
		return new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
				R.style.ZerionTheme_NoActionBar);
	}

	private static Object item(String type) throws Exception {
		Constructor<?> c = Class.forName(AllMediaActivity.class.getName()
				+ "$MediaItem").getDeclaredConstructors()[0];
		c.setAccessible(true);
		AttachmentHeader h = new AttachmentHeader(new GroupId(getRandomId()),
				new MessageId(getRandomId()), type);
		return c.newInstance(h, false, false, true, 1000L,
				new MessageId(getRandomId()));
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static RecyclerView.ViewHolder tile(String type) throws Exception {
		return tile(item(type));
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static RecyclerView.ViewHolder tile(Object item) throws Exception {
		Constructor<?> c = Class.forName(AllMediaActivity.class.getName()
				+ "$MediaAdapter").getDeclaredConstructors()[0];
		c.setAccessible(true);
		RecyclerView.Adapter adapter = (RecyclerView.Adapter)
				c.newInstance(new AllMediaActivity());
		List<Object> items = new ArrayList<>();
		items.add(item);
		Method set = adapter.getClass().getDeclaredMethod("setItems",
				List.class);
		set.setAccessible(true);
		set.invoke(adapter, items);
		assertEquals(2, adapter.getItemCount());
		assertEquals(AllMediaSections.ROW_HEADER, adapter.getItemViewType(0));
		assertEquals(AllMediaSections.ROW_FILE, adapter.getItemViewType(1));
		RecyclerView.ViewHolder head = adapter.onCreateViewHolder(
				new FrameLayout(ctx()), adapter.getItemViewType(0));
		adapter.onBindViewHolder(head, 0);
		assertEquals(ctx().getString(R.string.ch_media_files),
				((TextView) head.itemView).getText().toString());
		RecyclerView.ViewHolder h = adapter.onCreateViewHolder(
				new FrameLayout(ctx()), adapter.getItemViewType(1));
		adapter.onBindViewHolder(h, 1);
		return h;
	}

	@Test
	public void documentTilesSayTheKindInPlainWords() throws Exception {
		String[][] cases = {{"application/pdf", "PDF document"},
				{"text/plain", "Text document"}};
		for (String[] c : cases) {
			RecyclerView.ViewHolder h = tile(c[0]);
			TextView name = h.itemView.findViewById(R.id.document_name);
			assertEquals(c[0], c[1], name.getText().toString());
			assertTrue(c[0], String.valueOf(h.itemView
					.getContentDescription()).startsWith(c[1] + ", "));
		}
	}

	@Test
	public void aFileRowShowsItsSizeWhenItIsKnown() throws Exception {
		Object item = item("application/pdf");
		java.lang.reflect.Field size = item.getClass()
				.getDeclaredField("size");
		size.setAccessible(true);
		size.setLong(item, 1_258_291L);
		RecyclerView.ViewHolder h = tile(item);
		TextView detail = h.itemView.findViewById(R.id.chFileDetail);
		String expected = android.text.format.Formatter.formatShortFileSize(
				ctx(), 1_258_291L);
		assertTrue(detail.getText().toString(),
				detail.getText().toString().startsWith(expected));
		assertEquals("PDF document", ((TextView) h.itemView.findViewById(
				R.id.document_name)).getText().toString());
	}
}
