package dev.alder

import androidx.media3.exoplayer.DefaultLoadControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BufferSizeTest {
    private val mb = 1024L * 1024

    @Test fun largeHeapGets350Mb() = assertEquals((350 * mb).toInt(), bufferBytesFor(512 * mb))

    @Test fun middleHeapKeeps160MbFree() = assertEquals((224 * mb).toInt(), bufferBytesFor(384 * mb))

    @Test fun smallHeapKeepsMedia3Limit() {
        assertNull(bufferBytesFor(160 * mb))
        assertNull(bufferBytesFor(160 * mb + DefaultLoadControl.DEFAULT_VIDEO_BUFFER_SIZE))
    }
}
