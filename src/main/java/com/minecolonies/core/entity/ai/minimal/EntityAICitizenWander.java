package com.minecolonies.core.entity.ai.minimal;

import com.ldtteam.structurize.blockentities.interfaces.IBlueprintDataProviderBE;
import com.minecolonies.api.entity.ai.IStateAI;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.api.entity.ai.statemachine.states.IState;
import com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.TickingTransition;
import com.minecolonies.api.util.MathUtils;
import com.minecolonies.core.colony.managers.CitizenManager;
import com.minecolonies.core.colony.CitizenData;
import com.minecolonies.core.colony.eventhooks.citizenEvents.CitizenSocialEvent;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingLibrary;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity;
import com.minecolonies.core.colony.jobs.AbstractJobGuard;
import com.minecolonies.core.entity.ai.workers.education.EntityAIStudy;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.minecolonies.core.entity.other.SittingEntity;
import com.minecolonies.core.entity.pathfinding.navigation.EntityNavigationUtils;
import com.minecolonies.core.tileentities.TileEntityColonyBuilding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.*;

import static com.minecolonies.api.util.constant.Constants.DEFAULT_SPEED;
import static com.minecolonies.api.util.constant.Constants.TICKS_SECOND;
import static com.minecolonies.api.util.constant.SchematicTagConstants.*;
import static com.minecolonies.core.entity.ai.minimal.EntityAICitizenWander.WanderState.*;

/**
 * Entity action to wander randomly around.
 */
public class EntityAICitizenWander implements IStateAI
{
    /**
     * The different types of AIStates related to wandering.
     */
    public enum WanderState implements IState
    {
        GO_TO_LEISURE_SITE,
        WANDER_AT_LEISURE_SITE,
        CONVERSING,
        FAMILY_ACTIVITY,
        DATING,
        READ_A_BOOK
    }

    /**
     * The citizen that is wandering.
     */
    protected final EntityCitizen citizen;

    /**
     * Wandering speed.
     */
    protected final double speed;

    /**
     * Position to path to.
     */
    private BlockPos walkTo;

    /**
     * Leisure site to path to.
     */
    private BlockPos leisureSite;

    /** Ticks until this citizen may initiate another social interaction. */
    private int socialInteractionCooldown;

    /** True while this citizen is visiting a friend rather than a building leisure site. */
    private boolean seekingFriend;
    private int friendVisitTimer;

    /**
     * Instantiates this task.
     *
     * @param citizen the citizen.
     * @param speed   the speed.
     */
    public EntityAICitizenWander(final EntityCitizen citizen, final double speed)
    {
        super();
        this.citizen = citizen;
        this.speed = speed;

        citizen.getCitizenAI().addTransition(new TickingTransition<>(CitizenAIState.IDLE, () -> true, this::decide, 100));
        citizen.getCitizenAI().addTransition(new TickingTransition<>(CitizenAIState.IDLE, this::hasActiveConversation, () -> CONVERSING, 30));
        citizen.getCitizenAI().addTransition(new TickingTransition<>(GO_TO_LEISURE_SITE, () -> true, this::goToLeisureSite, 20));
        citizen.getCitizenAI().addTransition(new TickingTransition<>(WANDER_AT_LEISURE_SITE,
          () -> hasActiveDate(), () -> DATING, 40));
        citizen.getCitizenAI().addTransition(new TickingTransition<>(WANDER_AT_LEISURE_SITE,
          () -> hasActiveFamilyActivity(), () -> FAMILY_ACTIVITY, 35));
        citizen.getCitizenAI().addTransition(new TickingTransition<>(WANDER_AT_LEISURE_SITE,
          () -> hasActiveConversation(), () -> CONVERSING, 30));
        citizen.getCitizenAI().addTransition(new TickingTransition<>(WANDER_AT_LEISURE_SITE, () -> true, this::wanderAtLeisureSite, 20));
        citizen.getCitizenAI().addTransition(new TickingTransition<>(CONVERSING, () -> true, this::converse, 20));
        citizen.getCitizenAI().addTransition(new TickingTransition<>(FAMILY_ACTIVITY, () -> true, this::familyActivity, 20));
        citizen.getCitizenAI().addTransition(new TickingTransition<>(DATING, () -> true, this::date, 20));
        citizen.getCitizenAI().addTransition(new TickingTransition<>(READ_A_BOOK, () -> true, this::readABook, 20));
    }

    private IState readABook()
    {
        if (leisureSite == null)
        {
            walkTo = null;
            return CitizenAIState.IDLE;
        }

        if (walkTo != null)
        {
            if (!EntityNavigationUtils.walkToPos(citizen, walkTo, 3, true))
            {
                return READ_A_BOOK;
            }

            if (citizen.getRandom().nextInt(100) < 5)
            {
                citizen.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                walkTo = null;
                leisureSite = null;
                citizen.getCitizenData()
                  .getCitizenSkillHandler()
                  .tryLevelUpIntelligence(citizen.getCitizenData().getRandom(), EntityAIStudy.ONE_IN_X_CHANCE, citizen.getCitizenData());
                return CitizenAIState.IDLE;
            }

            citizen.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOOK));
            return READ_A_BOOK;
        }

        final BlockEntity blockEntity = citizen.level().getBlockEntity(leisureSite);
        if (blockEntity instanceof TileEntityColonyBuilding tileEntityColonyBuilding)
        {
            if (tileEntityColonyBuilding.getBuilding() instanceof BuildingLibrary buildingLibrary)
            {
                walkTo = buildingLibrary.getRandomBookShelf();
            }
            else if(tileEntityColonyBuilding.getBuilding() instanceof BuildingUniversity buildingUniversity)
            {
                walkTo = buildingUniversity.getRandomBookShelf();
            }
        }

        return READ_A_BOOK;
    }

    private IState goToLeisureSite()
    {
        if (leisureSite == null)
        {
            walkTo = null;
            return CitizenAIState.IDLE;
        }

        if (!EntityNavigationUtils.walkToPos(citizen, leisureSite, 3, true))
        {
            return GO_TO_LEISURE_SITE;
        }

        return WANDER_AT_LEISURE_SITE;
    }

    private IState wanderAtLeisureSite()
    {
        if (socialInteractionCooldown > 0)
        {
            socialInteractionCooldown -= 20;
        }
        else
        {
            trySocializeAtLeisureSite();
            socialInteractionCooldown = 20 * 30;
        }

        if (seekingFriend)
        {
            friendVisitTimer -= 20;
            if (friendVisitTimer <= 0)
            {
                seekingFriend = false;
                leisureSite = null;
                walkTo = null;
                return CitizenAIState.IDLE;
            }
            return WANDER_AT_LEISURE_SITE;
        }

        if (leisureSite == null || citizen.getRandom().nextInt(60 * 5) < 1)
        {
            leisureSite = null;
            walkTo = null;
            return CitizenAIState.IDLE;
        }

        if (walkTo != null && !EntityNavigationUtils.walkToPos(citizen, walkTo, 3, true))
        {
            return WANDER_AT_LEISURE_SITE;
        }

        final BlockEntity blockEntity = citizen.level().getBlockEntity(leisureSite);
        if (blockEntity instanceof IBlueprintDataProviderBE)
        {
            if (walkTo == null && citizen.getRandom().nextInt(10) <= 0)
            {
                EntityNavigationUtils.walkToRandomPosWithin(citizen, 10, DEFAULT_SPEED, ((IBlueprintDataProviderBE) blockEntity).getInWorldCorners(), citizen.level().isRaining());
                citizen.getCitizenAI().setCurrentDelay(30);
            }
            else if (walkTo == null && blockEntity instanceof TileEntityColonyBuilding
                && (((TileEntityColonyBuilding) blockEntity).getBuilding() instanceof BuildingLibrary
                || ((TileEntityColonyBuilding) blockEntity).getBuilding() instanceof BuildingUniversity)
                  && citizen.getRandom().nextInt(100) < 5)
            {
                return READ_A_BOOK;
            }
            else
            {
                final Map<String, Set<BlockPos>> map = ((IBlueprintDataProviderBE) blockEntity).getWorldTagNamePosMap();
                final List<BlockPos> sittingPos = new ArrayList<>(map.getOrDefault(TAG_SITTING, Collections.emptySet()));
                final List<BlockPos> insideSittingPos = new ArrayList<>(map.getOrDefault(TAG_SIT_IN, Collections.emptySet()));
                final List<BlockPos> outsideSittingPos = new ArrayList<>(map.getOrDefault(TAG_SIT_OUT, Collections.emptySet()));

                final List<BlockPos> insideStandingPos = new ArrayList<>(map.getOrDefault(TAG_STAND_IN, Collections.emptySet()));
                final List<BlockPos> outsideStandingPos = new ArrayList<>(map.getOrDefault(TAG_STAND_OUT, Collections.emptySet()));

                if (walkTo == null)
                {
                    if (citizen.level().isRaining() || MathUtils.RANDOM.nextBoolean())
                    {
                        if (!insideSittingPos.isEmpty() && MathUtils.RANDOM.nextBoolean())
                        {
                            walkTo = insideSittingPos.get(citizen.getRandom().nextInt(insideSittingPos.size()));
                            if (SittingEntity.isSittingPosOccupied(walkTo, citizen.level()))
                            {
                                walkTo = null;
                            }
                            else
                            {
                                return WANDER_AT_LEISURE_SITE;
                            }
                        }
                        else if (!insideStandingPos.isEmpty())
                        {
                            walkTo = insideStandingPos.get(citizen.getRandom().nextInt(insideStandingPos.size()));
                            return WANDER_AT_LEISURE_SITE;
                        }
                    }

                    if (!outsideSittingPos.isEmpty() && MathUtils.RANDOM.nextBoolean())
                    {
                        walkTo = outsideSittingPos.get(citizen.getRandom().nextInt(outsideSittingPos.size()));
                        if (SittingEntity.isSittingPosOccupied(walkTo, citizen.level()))
                        {
                            walkTo = null;
                        }
                        else
                        {
                            return WANDER_AT_LEISURE_SITE;
                        }
                    }
                    else if (!outsideStandingPos.isEmpty())
                    {
                        walkTo = outsideStandingPos.get(citizen.getRandom().nextInt(outsideStandingPos.size()));
                        return WANDER_AT_LEISURE_SITE;
                    }

                    if (!sittingPos.isEmpty())
                    {
                        walkTo = sittingPos.get(citizen.getRandom().nextInt(sittingPos.size()));
                        if (SittingEntity.isSittingPosOccupied(walkTo, citizen.level()))
                        {
                            walkTo = null;
                        }
                        else
                        {
                            return WANDER_AT_LEISURE_SITE;
                        }
                    }
                }
                else
                {
                    if (sittingPos.contains(walkTo) || insideSittingPos.contains(walkTo) || outsideSittingPos.contains(walkTo))
                    {
                        SittingEntity.sitDown(walkTo, citizen, TICKS_SECOND * 30);
                    }
                    citizen.getCitizenAI().setCurrentDelay(TICKS_SECOND * 30);
                    walkTo = null;
                }
            }

            return WANDER_AT_LEISURE_SITE;
        }
        return CitizenAIState.IDLE;
    }

    /**
     * Records an actual nearby encounter during leisure, rather than creating
     * relationships from random citizen pairs or background score changes.
     */
    private void trySocializeAtLeisureSite()
    {
        final CitizenManager manager = (CitizenManager) citizen.getCitizenData().getColony().getCitizenManager();
        final List<EntityCitizen> family = citizen.level().getEntitiesOfClass(EntityCitizen.class,
          citizen.getBoundingBox().inflate(5.0), other -> other != citizen && other.isAlive()
            && other.getCitizenData() != null
            && other.getCitizenData().getColony() == citizen.getCitizenData().getColony()
            && (citizen.getCitizenData().isRelatedTo(other.getCitizenData())
              || citizen.getCitizenData().getPartner() == other.getCitizenData()
              || other.getCitizenData().getPartner() == citizen.getCitizenData())
            && other.getCitizenAI().getState() == WANDER_AT_LEISURE_SITE);
        for (final EntityCitizen relative : family)
        {
            if (manager.getRelationshipManager().startFamilyActivity(citizen.getCitizenData(), relative.getCitizenData(),
                  citizen.level().getGameTime(), 200L))
            {
                return;
            }
        }

        final List<EntityCitizen> nearby = citizen.level().getEntitiesOfClass(EntityCitizen.class,
          citizen.getBoundingBox().inflate(5.0), other -> other != citizen
            && other.isAlive()
            && other.getCitizenData() != null
            && other.getCitizenData().isChild() == citizen.getCitizenData().isChild()
            && other.getCitizenColonyHandler().getColonyId() == citizen.getCitizenColonyHandler().getColonyId()
            && other.getCitizenAI().getState() == WANDER_AT_LEISURE_SITE
            && citizen.distanceToSqr(other) <= 16.0);
        if (nearby.size() >= 2 && manager.getRelationshipManager().tryMarkCommunityGathering(citizen.level().getGameTime()))
        {
            final BlockPos eventPos = leisureSite == null ? citizen.blockPosition() : leisureSite;
            citizen.getCitizenData().getColony().getEventDescriptionManager().addEventDescription(
              new CitizenSocialEvent(eventPos, citizen.getCitizenData().getName(), "Community gathering",
                (nearby.size() + 1) + " participants"));
        }
        if (nearby.isEmpty())
        {
            return;
        }

        nearby.sort(Comparator
          .comparingInt((EntityCitizen other) -> manager.getRelationshipManager().getFriendship(
            citizen.getCitizenData().getId(), other.getCitizenData().getId()) * 4
            + manager.getRelationshipManager().getPersonalityCompatibility(citizen.getCitizenData(), other.getCitizenData())
            + (manager.getRelationshipManager().areDating(citizen.getCitizenData().getId(), other.getCitizenData().getId()) ? 1000 : 0))
          .reversed()
          .thenComparingDouble(citizen::distanceToSqr));
        final long worldTime = citizen.level().getGameTime();
        for (final EntityCitizen other : nearby)
        {
            if (other.getCitizenData() == null || other.getCitizenData().getColony() != citizen.getCitizenData().getColony()
                  || other.getCitizenData().isChild() != citizen.getCitizenData().isChild())
            {
                continue;
            }

            manager.getRelationshipManager().recordEncounter(citizen.getCitizenData(), other.getCitizenData(), worldTime);
            if (other.getCitizenAI().getState() == WANDER_AT_LEISURE_SITE && citizen.distanceToSqr(other) <= 16.0)
            {
                if (!citizen.getCitizenData().isChild() && citizen.getCitizenData().getPartner() == null
                      && other.getCitizenData().getPartner() == null
                      && manager.getRelationshipManager().hasMutualRomanticInterest(
                        citizen.getCitizenData().getId(), other.getCitizenData().getId())
                      && manager.getRelationshipManager().startDate(citizen.getCitizenData().getId(),
                        other.getCitizenData().getId(), worldTime, 600L))
                {
                    break;
                }
                final int friendship = manager.getRelationshipManager().getFriendship(
                  citizen.getCitizenData().getId(), other.getCitizenData().getId());
                final boolean dating = manager.getRelationshipManager().areDating(
                  citizen.getCitizenData().getId(), other.getCitizenData().getId());
                // Established friends spend longer together; dating couples
                // reserve a longer shared leisure period.
                final long sharedTime = dating ? 600L : 100L + Math.min(500L, friendship * 5L);
                if (manager.getRelationshipManager().startConversation(citizen.getCitizenData().getId(),
                      other.getCitizenData().getId(), worldTime, sharedTime))
                {
                    break;
                }
            }
        }
    }

    private boolean hasActiveFamilyActivity()
    {
        final CitizenManager manager = (CitizenManager) citizen.getCitizenData().getColony().getCitizenManager();
        for (final EntityCitizen other : citizen.level().getEntitiesOfClass(EntityCitizen.class,
          citizen.getBoundingBox().inflate(5.0), candidate -> candidate != citizen && candidate.isAlive()
            && candidate.getCitizenData() != null
            && candidate.getCitizenData().getColony() == citizen.getCitizenData().getColony()))
        {
            if (manager.getRelationshipManager().hasFamilyActivity(citizen.getCitizenData().getId(), other.getCitizenData().getId()))
            {
                return true;
            }
        }
        return false;
    }

    private IState familyActivity()
    {
        final CitizenManager manager = (CitizenManager) citizen.getCitizenData().getColony().getCitizenManager();
        for (final EntityCitizen relative : citizen.level().getEntitiesOfClass(EntityCitizen.class,
          citizen.getBoundingBox().inflate(5.0), candidate -> candidate != citizen && candidate.isAlive()
            && candidate.getCitizenData() != null
            && candidate.getCitizenData().getColony() == citizen.getCitizenData().getColony()
            && manager.getRelationshipManager().hasFamilyActivity(citizen.getCitizenData().getId(), candidate.getCitizenData().getId())))
        {
            if (citizen.distanceToSqr(relative) > 25.0)
            {
                manager.getRelationshipManager().cancelFamilyActivity(citizen.getCitizenData().getId(), relative.getCitizenData().getId());
                return CitizenAIState.IDLE;
            }
            citizen.getNavigation().stop();
            relative.getNavigation().stop();
            citizen.lookAt(relative, 30.0F, 30.0F);
            relative.lookAt(citizen, 30.0F, 30.0F);
            emitSocialIndicator(ParticleTypes.COMPOSTER);
            final boolean completed = manager.getRelationshipManager().completeFamilyActivity(
              citizen.getCitizenData(), relative.getCitizenData(), citizen.level().getGameTime());
            final int familyActivityCount = manager.getRelationshipManager().getFamilyActivityCount(
              citizen.getCitizenData().getId(), relative.getCitizenData().getId());
            if (completed && (familyActivityCount == 1 || familyActivityCount % 5 == 0))
            {
                recordSocialMilestone(relative, "Family time");
            }
            return FAMILY_ACTIVITY;
        }
        return CitizenAIState.IDLE;
    }

    private boolean hasActiveDate()
    {
        final CitizenManager manager = (CitizenManager) citizen.getCitizenData().getColony().getCitizenManager();
        for (final EntityCitizen other : citizen.level().getEntitiesOfClass(EntityCitizen.class,
          citizen.getBoundingBox().inflate(5.0), candidate -> candidate != citizen && candidate.isAlive()
            && candidate.getCitizenData() != null && !candidate.getCitizenData().isChild()
            && candidate.getCitizenData().getColony() == citizen.getCitizenData().getColony()))
        {
            if (manager.getRelationshipManager().hasDate(citizen.getCitizenData().getId(), other.getCitizenData().getId()))
            {
                return true;
            }
        }
        return false;
    }

    private boolean hasActiveConversation()
    {
        final CitizenManager manager = (CitizenManager) citizen.getCitizenData().getColony().getCitizenManager();
        for (final EntityCitizen other : citizen.level().getEntitiesOfClass(EntityCitizen.class,
          citizen.getBoundingBox().inflate(5.0), candidate -> candidate != citizen && candidate.isAlive()
            && candidate.getCitizenData() != null
            && candidate.getCitizenData().getColony() == citizen.getCitizenData().getColony()))
        {
            if (manager.getRelationshipManager().hasConversation(citizen.getCitizenData().getId(), other.getCitizenData().getId()))
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Both adults remain together for the date session; dating status is awarded only after two completed dates.
     */
    private IState date()
    {
        final CitizenManager manager = (CitizenManager) citizen.getCitizenData().getColony().getCitizenManager();
        for (final EntityCitizen other : citizen.level().getEntitiesOfClass(EntityCitizen.class,
          citizen.getBoundingBox().inflate(5.0), candidate -> candidate != citizen && candidate.isAlive()
            && candidate.getCitizenData() != null && !candidate.getCitizenData().isChild()
            && candidate.getCitizenData().getColony() == citizen.getCitizenData().getColony()
            && manager.getRelationshipManager().hasDate(citizen.getCitizenData().getId(), candidate.getCitizenData().getId())))
        {
            if (citizen.distanceToSqr(other) > 25.0)
            {
                manager.getRelationshipManager().cancelDate(citizen.getCitizenData().getId(), other.getCitizenData().getId());
                return CitizenAIState.IDLE;
            }
            citizen.getNavigation().stop();
            other.getNavigation().stop();
            citizen.lookAt(other, 30.0F, 30.0F);
            other.lookAt(citizen, 30.0F, 30.0F);
            emitSocialIndicator(ParticleTypes.HEART);
            final boolean wasDating = manager.getRelationshipManager().areDating(
              citizen.getCitizenData().getId(), other.getCitizenData().getId());
            final boolean completed = manager.getRelationshipManager().completeDate(
              citizen.getCitizenData(), other.getCitizenData(), citizen.level().getGameTime());
            if (completed && !wasDating && manager.getRelationshipManager().areDating(
                  citizen.getCitizenData().getId(), other.getCitizenData().getId()))
            {
                recordSocialMilestone(other, "Started dating");
            }
            return DATING;
        }
        return CitizenAIState.IDLE;
    }

    private void recordSocialMilestone(final EntityCitizen other, final String label)
    {
        final BlockPos eventPos = citizen.getCitizenData().getHomePosition() == null
          ? citizen.blockPosition() : citizen.getCitizenData().getHomePosition();
        citizen.getCitizenData().getColony().getEventDescriptionManager().addEventDescription(
          new CitizenSocialEvent(eventPos, citizen.getCitizenData().getName(), label, other.getCitizenData().getName()));
    }

    private IState converse()
    {
        final CitizenManager manager = (CitizenManager) citizen.getCitizenData().getColony().getCitizenManager();
        for (final EntityCitizen other : citizen.level().getEntitiesOfClass(EntityCitizen.class,
          citizen.getBoundingBox().inflate(5.0), candidate -> candidate != citizen && candidate.isAlive()
            && candidate.getCitizenData() != null
            && candidate.getCitizenData().getColony() == citizen.getCitizenData().getColony()
            && manager.getRelationshipManager().hasConversation(citizen.getCitizenData().getId(), candidate.getCitizenData().getId())))
        {
            if (citizen.distanceToSqr(other) > 25.0)
            {
                manager.getRelationshipManager().cancelConversation(citizen.getCitizenData().getId(), other.getCitizenData().getId());
                return CitizenAIState.IDLE;
            }

            citizen.getNavigation().stop();
            other.getNavigation().stop();
            citizen.lookAt(other, 30.0F, 30.0F);
            other.lookAt(citizen, 30.0F, 30.0F);
            emitSocialIndicator(ParticleTypes.HAPPY_VILLAGER);
            manager.getRelationshipManager().completeConversation(citizen.getCitizenData(), other.getCitizenData(), citizen.level().getGameTime());
            return CONVERSING;
        }

        return CitizenAIState.IDLE;
    }

    /** Emits a visible, low-frequency marker while a social session is active. */
    private void emitSocialIndicator(final ParticleOptions particle)
    {
        if (citizen.level() instanceof ServerLevel serverLevel && citizen.level().getGameTime() % 10L == 0L)
        {
            serverLevel.sendParticles(particle, citizen.getX(), citizen.getY() + 2.2D, citizen.getZ(), 1, 0.12D, 0.12D, 0.12D, 0.0D);
        }
    }

    private IState decide()
    {
        seekingFriend = false;
        friendVisitTimer = 0;
        if (!canUse())
        {
            return CitizenAIState.IDLE;
        }

        // Family members receive priority over ordinary friendship visits.
        if (citizen.getRandom().nextInt(100) < 20)
        {
            final List<EntityCitizen> relatives = citizen.level().getEntitiesOfClass(EntityCitizen.class,
              citizen.getBoundingBox().inflate(16.0), other -> other != citizen && other.isAlive()
                && other.getCitizenData() != null
                && other.getCitizenData().getColony() == citizen.getCitizenData().getColony()
                && (citizen.getCitizenData().isRelatedTo(other.getCitizenData())
                  || citizen.getCitizenData().getPartner() == other.getCitizenData()
                  || other.getCitizenData().getPartner() == citizen.getCitizenData())
                && other.getCitizenAI().getState() == WANDER_AT_LEISURE_SITE);
            relatives.sort(Comparator.comparingDouble(citizen::distanceToSqr));
            if (!relatives.isEmpty())
            {
                leisureSite = relatives.get(0).blockPosition();
                walkTo = null;
                seekingFriend = true;
                friendVisitTimer = 20 * 60;
                citizen.getCitizenAI().setCurrentDelay(20);
                return GO_TO_LEISURE_SITE;
            }
        }

        // Sociable citizens sometimes seek an already established friend
        // who is currently spending leisure time nearby.
        final CitizenData citizenData = (CitizenData) citizen.getCitizenData();
        final int sociability = citizenData.getPersonality().getSociability();
        if (sociability >= 35 && citizen.getRandom().nextInt(100) < sociability / 5)
        {
            final CitizenManager manager = (CitizenManager) citizen.getCitizenData().getColony().getCitizenManager();
            final List<EntityCitizen> friends = citizen.level().getEntitiesOfClass(EntityCitizen.class,
              citizen.getBoundingBox().inflate(16.0), other -> other != citizen && other.isAlive()
                && other.getCitizenData() != null
                && other.getCitizenData().getColony() == citizen.getCitizenData().getColony()
                && other.getCitizenData().isChild() == citizen.getCitizenData().isChild()
                && other.getCitizenAI().getState() == WANDER_AT_LEISURE_SITE
                && (citizen.getCitizenData().isChild() || manager.getRelationshipManager().getFriendship(
                  citizen.getCitizenData().getId(), other.getCitizenData().getId()) >= 8));
            friends.sort(Comparator
              .comparingInt((EntityCitizen other) -> manager.getRelationshipManager().getFriendship(
                citizen.getCitizenData().getId(), other.getCitizenData().getId())
                + (citizen.getCitizenData().getSiblings().contains(other.getCitizenData().getId()) ? 100 : 0)).reversed()
              .thenComparingDouble(citizen::distanceToSqr));
            if (!friends.isEmpty())
            {
                leisureSite = friends.get(0).blockPosition();
                walkTo = null;
                seekingFriend = true;
                friendVisitTimer = 20 * 60;
                citizen.getCitizenAI().setCurrentDelay(20);
                return GO_TO_LEISURE_SITE;
            }
        }

        final int randomBit = citizen.getRandom().nextInt(100);
        final int personalityLeisureChance = 1 + (citizenData.getPersonality().getPlayfulness()
          + citizenData.getPersonality().getSociability()) / 25;
        if (randomBit < personalityLeisureChance)
        {
            leisureSite = citizen.getCitizenColonyHandler().getColonyOrRegister().getServerBuildingManager().getRandomLeisureSite();
            if (leisureSite == null)
            {
                if (citizen.getCitizenData().getHomeBuilding() != null)
                {
                    leisureSite = citizen.getCitizenData().getHomeBuilding().getPosition();
                }
                else
                {
                    leisureSite = citizen.getCitizenColonyHandler().getColonyOrRegister().getCenter();
                }
            }

            if (leisureSite != null)
            {
                citizen.getCitizenAI().setCurrentDelay(60 * 20);
                return GO_TO_LEISURE_SITE;
            }
        }

        EntityNavigationUtils.walkToRandomPos(citizen, 10, this.speed);
        return CitizenAIState.IDLE;
    }

    public boolean canUse()
    {
        return citizen.getNavigation().isDone() && !citizen.isBaby()
                 && !(citizen.getCitizenData().getJob() instanceof AbstractJobGuard);
    }
}
