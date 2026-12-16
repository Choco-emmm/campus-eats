package com.campuseats.ui.eat

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DeckLayersTest {

    @Test
    fun `zero or one candidate shows no back layer`() {
        assertThat(deckBackLayerCount(0)).isEqualTo(0)
        assertThat(deckBackLayerCount(1)).isEqualTo(0)
    }

    @Test
    fun `two candidates show one back layer`() {
        assertThat(deckBackLayerCount(2)).isEqualTo(1)
    }

    @Test
    fun `three or more candidates cap at two back layers`() {
        assertThat(deckBackLayerCount(3)).isEqualTo(2)
        assertThat(deckBackLayerCount(4)).isEqualTo(2)
        assertThat(deckBackLayerCount(100)).isEqualTo(2)
        assertThat(deckBackLayerCount(Int.MAX_VALUE)).isEqualTo(2)
    }

    @Test
    fun `negative candidates are treated as zero`() {
        assertThat(deckBackLayerCount(-1)).isEqualTo(0)
        assertThat(deckBackLayerCount(Int.MIN_VALUE)).isEqualTo(0)
    }
}
