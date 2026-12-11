package com.minecolonies.core.colony;

import net.minecraft.nbt.CompoundTag;

import java.util.Random;

/**
 * Persistent, lightweight personality traits for a citizen.
 *
 * Values are normalized to the inclusive range [0, 100].
 */
public final class CitizenPersonality
{
    private static final String TAG_VERSION = "Version";
    private static final String TAG_SOCIAL = "Social";
    private static final String TAG_EMPATHY = "Empathy";
    private static final String TAG_CURIOSITY = "Curiosity";
    private static final String TAG_AMBITION = "Ambition";
    private static final String TAG_PLAYFULNESS = "Playfulness";

    private int sociability;
    private int empathy;
    private int curiosity;
    private int ambition;
    private int playfulness;

    private CitizenPersonality(final int sociability, final int empathy, final int curiosity, final int ambition, final int playfulness)
    {
        this.sociability = clamp(sociability);
        this.empathy = clamp(empathy);
        this.curiosity = clamp(curiosity);
        this.ambition = clamp(ambition);
        this.playfulness = clamp(playfulness);
    }

    /** Generate a stable personality once when the citizen is created. */
    public static CitizenPersonality generate(final Random random)
    {
        return new CitizenPersonality(
          random.nextInt(101),
          random.nextInt(101),
          random.nextInt(101),
          random.nextInt(101),
          random.nextInt(101));
    }

    public int getSociability()
    {
        return sociability;
    }

    public int getEmpathy()
    {
        return empathy;
    }

    public int getCuriosity()
    {
        return curiosity;
    }

    public int getAmbition()
    {
        return ambition;
    }

    public int getPlayfulness()
    {
        return playfulness;
    }

    public CompoundTag serializeNBT()
    {
        final CompoundTag tag = new CompoundTag();
        tag.putInt(TAG_VERSION, 1);
        tag.putInt(TAG_SOCIAL, sociability);
        tag.putInt(TAG_EMPATHY, empathy);
        tag.putInt(TAG_CURIOSITY, curiosity);
        tag.putInt(TAG_AMBITION, ambition);
        tag.putInt(TAG_PLAYFULNESS, playfulness);
        return tag;
    }

    public void deserializeNBT(final CompoundTag tag)
    {
        sociability = clamp(tag.getInt(TAG_SOCIAL));
        empathy = clamp(tag.getInt(TAG_EMPATHY));
        curiosity = clamp(tag.getInt(TAG_CURIOSITY));
        ambition = clamp(tag.getInt(TAG_AMBITION));
        playfulness = clamp(tag.getInt(TAG_PLAYFULNESS));
    }

    private static int clamp(final int value)
    {
        return Math.max(0, Math.min(100, value));
    }
}