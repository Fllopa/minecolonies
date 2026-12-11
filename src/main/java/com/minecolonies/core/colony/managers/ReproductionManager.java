package com.minecolonies.core.colony.managers;

import com.minecolonies.api.MinecoloniesAPIProxy;
import com.minecolonies.api.advancements.AdvancementTriggers;
import com.minecolonies.api.colony.ICitizen;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.managers.interfaces.IReproductionManager;
import com.minecolonies.api.util.BlockPosUtil;
import com.minecolonies.api.util.MessageUtils;
import com.minecolonies.core.colony.Colony;
import com.minecolonies.core.colony.buildings.modules.LivingBuildingModule;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingTownHall;
import com.minecolonies.core.colony.eventhooks.citizenEvents.CitizenBornEvent;
import com.minecolonies.core.util.AdvancementUtils;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.TickRateConstants.MAX_TICKRATE;
import static com.minecolonies.api.util.constant.StatisticsConstants.BIRTH;
import static com.minecolonies.api.util.constant.TranslationConstants.MESSAGE_NEW_CHILD_BORN;
import static com.minecolonies.core.colony.CitizenData.SUFFIXES;

/**
 * Repo manager to spawn children.
 */
public class ReproductionManager implements IReproductionManager
{
    /**
     * The time in seconds before the initial try to spawn. 5 minutes between each attempt.
     */
    private static final int MIN_TIME_BEFORE_SPAWNTRY = 20 * 60 * 5;

    /**
     * Interval at which the childen are created, in ticks. Every 10 min it tries to spawn a child.
     */
    private final static int CHILD_SPAWN_INTERVAL = 20 * 60 * 10;

    /**
     * Min necessary citizens for reproduction.
     */
    private static final int MIN_SIZE_FOR_REPRO   = 2;

    /**
     * The timer counting ticks to the next time creating a child
     */
    private int childCreationTimer;

    /**
     * The colony the manager belongs to.
     */
    private final Colony colony;

    /**
     * Random function for the manager to use.
     */
    private Random random = new Random();

    /**
     * Create a new reproduction manager.
     * @param colony the colony to spawn kids for.
     */
    public ReproductionManager(final Colony colony)
    {
        this.colony = colony;
        childCreationTimer = random.nextInt(CHILD_SPAWN_INTERVAL) + MIN_TIME_BEFORE_SPAWNTRY;
    }

    @Override
    public void onColonyTick(@NotNull final IColony colony)
    {
        if ( (childCreationTimer -= MAX_TICKRATE) <= 0)
        {
            childCreationTimer = (MIN_TIME_BEFORE_SPAWNTRY + random.nextInt(CHILD_SPAWN_INTERVAL)) * (colony.getCitizenManager().getCurrentCitizenCount() / Math.max(4, colony.getCitizenManager().getMaxCitizens()));
            trySpawnChild();
        }
    }

    /**
     * Try to spawn a new citizen as child. Mom / dad entities are required and chosen randomly in this hut. Childs inherit stats from their parents, avergaged +-2 Childs get
     * assigned to a free housing slot in the colony to be raised there, if the house has an adult living there the child takes its name and gets raised by it.
     */
    public void trySpawnChild()
    {
        // Spawn a child when adults are present
        if (colony.getSettings().getSetting(BuildingTownHall.MOVE_IN).getValue() && colony.getCitizenManager().getCurrentCitizenCount() < colony.getCitizenManager().getMaxCitizens() && colony.getCitizenManager().getCurrentCitizenCount() >= Math.min(MIN_SIZE_FOR_REPRO, MinecoloniesAPIProxy.getInstance().getConfig().getServer().initialCitizenAmount.get()))
        {
            final IBuilding newHome = colony.getServerBuildingManager().getHouseWithSpareBed();
            if (newHome == null)
            {
                return;
            }

            final LivingBuildingModule module = newHome.getFirstModuleOccurance(LivingBuildingModule.class);
            final List<ICitizenData> assignedCitizens = module.getAssignedCitizen();
            assignedCitizens.removeIf(ICitizen::isChild);

            // A child may only be born to an adult couple whose relationship AI has
            // explicitly advanced them to the dating state. Housing alone is not enough.
            final CitizenRelationshipManager relationships = ((CitizenManager) colony.getCitizenManager()).getRelationshipManager();
            ICitizenData firstParent = null;
            ICitizenData secondParent = null;
            for (int firstIndex = 0; firstIndex < assignedCitizens.size() && firstParent == null; firstIndex++)
            {
                final ICitizenData candidateFirst = assignedCitizens.get(firstIndex);
                if (candidateFirst.isChild())
                {
                    continue;
                }

                for (int secondIndex = firstIndex + 1; secondIndex < assignedCitizens.size(); secondIndex++)
                {
                    final ICitizenData candidateSecond = assignedCitizens.get(secondIndex);
                    if (candidateSecond.isChild() || candidateFirst.isFemale() == candidateSecond.isFemale()
                          || candidateFirst.isRelatedTo(candidateSecond)
                          || !relationships.areDating(candidateFirst.getId(), candidateSecond.getId()))
                    {
                        continue;
                    }

                    final boolean unpaired = candidateFirst.getPartner() == null && candidateSecond.getPartner() == null;
                    final boolean alreadyPartners = candidateFirst.getPartner() == candidateSecond
                      && candidateSecond.getPartner() == candidateFirst;
                    if (unpaired || alreadyPartners)
                    {
                        firstParent = candidateFirst;
                        secondParent = candidateSecond;
                        break;
                    }
                }
            }

            if (firstParent == null || secondParent == null)
            {
                return;
            }

            boolean isOnlyChildInColony = true;
            for (final ICitizenData data : colony.getCitizenManager().getCitizens())
            {
                if (data.isChild())
                {
                    isOnlyChildInColony = false;
                    break;
                }
            }

            final ICitizenData newCitizen = colony.getCitizenManager().createAndRegisterCivilianData();
            firstParent.setPartner(secondParent.getId());
            secondParent.setPartner(firstParent.getId());

            newCitizen.getCitizenSkillHandler().init(colony, firstParent, secondParent, random);
            newCitizen.setIsChild(true);

            final List<String> possibleSuffixes = new ArrayList<>();
            if (firstParent != null)
            {
                newCitizen.addSiblings(firstParent.getChildren().toArray(new Integer[0]));
                firstParent.addChildren(newCitizen.getId());
                possibleSuffixes.add(firstParent.getTextureSuffix());
            }

            if (secondParent != null)
            {
                newCitizen.addSiblings(secondParent.getChildren().toArray(new Integer[0]));
                secondParent.addChildren(newCitizen.getId());
                possibleSuffixes.add(secondParent.getTextureSuffix());
            }

            newCitizen.setParents(firstParent.getName(), secondParent.getName());
            newCitizen.generateName(random, firstParent.getName(), secondParent.getName(), colony.getCitizenNameFile());

            module.assignCitizen(newCitizen);

            for (final int sibling : newCitizen.getSiblings())
            {
                final ICitizenData siblingData = colony.getCitizenManager().getCivilian(sibling);
                if (siblingData != null)
                {
                    siblingData.addSiblings(newCitizen.getId());
                }
            }

            if (possibleSuffixes.contains("_w") && possibleSuffixes.contains("_d"))
            {
                possibleSuffixes.add("_b");
            }

            if (possibleSuffixes.isEmpty())
            {
                possibleSuffixes.addAll(SUFFIXES);
            }

            newCitizen.setSuffix(possibleSuffixes.get(random.nextInt(possibleSuffixes.size())));

            final int populationCount = colony.getCitizenManager().getCurrentCitizenCount();
            AdvancementUtils.TriggerAdvancementPlayersForColony(colony, playerMP -> AdvancementTriggers.COLONY_POPULATION.get().trigger(playerMP, populationCount));

            colony.getCitizenManager().spawnOrCreateCitizen(newCitizen, colony.getWorld(), newHome.getPosition());
            if (isOnlyChildInColony)
            {
                MessageUtils.format(MESSAGE_NEW_CHILD_BORN, newCitizen.getName(), colony.getName()).sendTo(colony).forManagers();
            }

            colony.getEventDescriptionManager().addEventDescription(new CitizenBornEvent(newHome.getPosition(), newCitizen.getName()));
            colony.getStatisticsManager().increment(BIRTH, colony.getDay());
        }
    }

}
