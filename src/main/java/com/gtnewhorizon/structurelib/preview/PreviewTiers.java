package com.gtnewhorizon.structurelib.preview;

import java.util.Map;

import com.github.bsideup.jabel.Desugar;

/**
 * The highest projector tier, and the highest value of each channel, that change a structure. A channel is listed when
 * one of the structure's elements reports it, or the structure declares it with an upper bound. A reported channel
 * whose element places the same blocks at every value has the value 1.
 */
@Desugar
public record PreviewTiers(int maxTier, Map<String, Integer> maxChannelValues) {}
