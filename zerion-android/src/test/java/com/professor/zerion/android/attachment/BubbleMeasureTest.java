package com.professor.zerion.android.attachment;

import com.professor.zerion.android.attachment.media.Size;
import com.professor.zerion.android.untrusted.ImageDecodeServiceTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class BubbleMeasureTest {

	private static String measured(byte[] image) throws IOException {
		Size size = AttachmentRetrieverImpl.measured(
				new ByteArrayInputStream(image));
		return size.getWidth() + "x" + size.getHeight() + " "
				+ size.getMimeType();
	}

	@Test
	public void aBubbleIsMeasuredFromTheHeaderAndTurnedTheWayItIsShown()
			throws IOException {
		assertEquals("800x600 image/jpeg", measured(
				ImageDecodeServiceTest.jpeg(800, 600)));
		assertEquals("800x600 image/jpeg", measured(
				ImageDecodeServiceTest.jpeg(800, 600, 1)));
		assertEquals("800x600 image/jpeg", measured(
				ImageDecodeServiceTest.jpeg(800, 600, 3)));
		for (int turned : new int[] {5, 6, 7, 8}) {
			assertEquals("600x800 image/jpeg",
					measured(ImageDecodeServiceTest.jpeg(800, 600, turned)));
		}
		byte[] gif = {'G', 'I', 'F', '8', '9', 'a', 3, 0, 2, 0, 0, 0, 0, 0x2C,
				0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 1, 0, 0x3B};
		assertEquals("3x2 image/gif", measured(gif));
		try {
			measured(ImageDecodeServiceTest.jpeg(9000, 9000));
			fail("an image over the pixel limit was measured");
		} catch (IOException expected) {
			assertEquals("image dimensions not accepted",
					expected.getMessage());
		}
	}
}
