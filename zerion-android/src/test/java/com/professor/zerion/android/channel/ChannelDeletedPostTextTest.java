package com.professor.zerion.android.channel;

import android.content.Context;

import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.channel.ChannelConstants;
import org.zerionproject.app.api.channel.ChannelPost;

import java.util.Collections;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ChannelDeletedPostTextTest {

	private final Context ctx = ApplicationProvider.getApplicationContext();

	@Test
	public void aDeletionIsDescribedFromItsState() {
		ChannelPost gone = post("the original words").asDeleted();
		assertEquals(ctx.getString(R.string.channels_post_deleted),
				CommentedPost.body(ctx, gone));
		assertEquals(ctx.getString(R.string.channels_post_deleted),
				ChannelListFragment.summarisePost(ctx, gone));
	}

	@Test
	@Config(qualifiers = "de")
	public void aPostThatOnlySaysDeletedIsQuotedAsWritten() {
		ChannelPost literal = post(ChannelConstants.DELETED_POST_PLACEHOLDER);
		assertEquals(ChannelConstants.DELETED_POST_PLACEHOLDER,
				CommentedPost.body(ctx, literal));
		assertEquals("[gel\u00f6scht]", CommentedPost.body(ctx,
				literal.asDeleted()));
	}

	private static ChannelPost post(String body) {
		return new ChannelPost(new byte[32], 1L, new byte[32], 0L, body,
				Collections.<ChannelPost.ChannelAttachment>emptyList(), 0L,
				new byte[64], false);
	}
}
