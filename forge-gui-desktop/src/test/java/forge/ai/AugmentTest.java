package forge.ai;

import static org.testng.Assert.*;

import org.testng.annotations.Test;

import forge.card.CardType;
import forge.game.Game;
import forge.game.ability.AbilityUtils;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.trigger.Trigger;
import forge.game.trigger.TriggerType;
import forge.game.zone.ZoneType;

/**
 * Augment and host (Unstable, Unsanctioned): combining, what the combined creature is, and what
 * happens to it afterwards.
 */
public class AugmentTest extends AITest {

    private SpellAbility augmentAbility(Card augment) {
        return augment.getSpellAbilities().stream()
                .filter(sa -> sa.getApi() == ApiType.Augment && sa.getRestrictions().getZone() == ZoneType.Hand)
                .findFirst().orElseThrow(() -> new AssertionError(augment + " has no augment ability"));
    }

    private void resolve(Game game, Player activator, SpellAbility sa, Card target) {
        game.getAction().checkStateEffects(true); // registers the triggers of cards the test added
        sa.setActivatingPlayer(activator);
        if (target != null) {
            sa.getTargets().add(target);
        }
        AbilityUtils.resolve(sa);
        game.getAction().checkStateEffects(true);
    }

    private Card augment(Game game, Player p, String augmentName, Card host) {
        Card augment = addCardToZone(augmentName, p, ZoneType.Hand);
        resolve(game, p, augmentAbility(augment), host);
        return augment;
    }

    /** Puts a spell on the stack with its target and resolves it, then everything it triggers. */
    private void cast(Game game, Player caster, SpellAbility sa, Card target) {
        game.getAction().checkStateEffects(true);
        sa.setActivatingPlayer(caster);
        sa.getTargets().add(target);
        game.getStack().add(sa);
        resolveTriggers(game);
    }

    private void resolveTriggers(Game game) {
        game.getAction().checkStateEffects(true);
        game.getStack().addAllTriggeredAbilitiesToStack();
        while (!game.getStack().isEmpty()) {
            game.getStack().resolveStack();
            game.getAction().checkStateEffects(true);
            game.getStack().addAllTriggeredAbilitiesToStack();
        }
    }

    private boolean hasTrigger(Card c, TriggerType mode) {
        for (Trigger t : c.getTriggers()) {
            if (t.getMode() == mode) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void testCombinedCreature() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Card kitten = addCard("Adorable Kitten", p);
        Card half = augment(game, p, "Half-Kitten, Half-", kitten);

        assertEquals(kitten.getName(), "Half-Kitten, Half-Kitten");
        assertEquals(kitten.getNetPower(), 2, "1/1 host and +1/+2 augment");
        assertEquals(kitten.getNetToughness(), 3);
        assertTrue(kitten.getType().hasCreatureType("Cat"));
        assertFalse(kitten.getType().hasSupertype(CardType.Supertype.Host), "a combined creature is no longer a host");
        assertEquals(half.getZone().getZoneType(), ZoneType.Merged);
        assertFalse(hasTrigger(kitten, TriggerType.ChangesZone), "the host's enters ability is covered");
        assertTrue(hasTrigger(kitten, TriggerType.DamageDoneOnce), "the augment's trigger condition with the host's effect");
    }

    @Test
    public void testHyphenatedNameHasNoSpace() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Card engine = addCard("Gnome-Made Engine", p);
        augment(game, p, "Robo-", engine);
        assertEquals(engine.getName(), "Robo-Engine");
    }

    @Test
    public void testOnlyHostsCanBeTargeted() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Card bears = addCard("Grizzly Bears", p);
        Card kitten = addCard("Adorable Kitten", p);
        SpellAbility sa = augmentAbility(addCardToZone("Half-Kitten, Half-", p, ZoneType.Hand));
        sa.setActivatingPlayer(p);
        assertFalse(sa.canTarget(bears));
        assertTrue(sa.canTarget(kitten));

        augment(game, p, "Rhino-", kitten);
        assertFalse(sa.canTarget(kitten), "one augment per host");
    }

    @Test
    public void testSorcerySpeedExceptNinja() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Player opp = game.getPlayers().get(0);
        addCard("Adorable Kitten", p);
        SpellAbility kitten = augmentAbility(addCardToZone("Half-Kitten, Half-", p, ZoneType.Hand));
        SpellAbility ninja = augmentAbility(addCardToZone("Ninja", p, ZoneType.Hand));
        kitten.setActivatingPlayer(p);
        ninja.setActivatingPlayer(p);

        game.getPhaseHandler().devModeSet(PhaseType.UPKEEP, opp);
        assertFalse(kitten.canPlay(), "augment only as a sorcery");
        assertTrue(ninja.canPlay(), "Ninja augments any time you could cast an instant");
    }

    @Test
    public void testSplicedTriggerUsesTheHostsEffect() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Card engine = addCard("Gnome-Made Engine", p);
        augment(game, p, "Serpentine", engine);
        assertEquals(countCardsWithName(game, "Gnome Token"), 0);

        Card forest = addCardToZone("Forest", p, ZoneType.Hand);
        game.getAction().checkStateEffects(true);
        game.getAction().moveToPlay(forest, null, null);
        resolveTriggers(game);
        assertEquals(countCardsWithName(game, "Gnome Token"), 1, "landfall makes the engine's Gnome");
    }

    @Test
    public void testSurgeonGeneralCommanderDraws() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        fillLibrary(p, 5);
        addCard("Surgeon General Commander", p);
        Card kitten = addCard("Adorable Kitten", p);
        Card augment = addCardToZone("Half-Kitten, Half-", p, ZoneType.Hand);
        int hand = p.getCardsIn(ZoneType.Hand).size();

        resolve(game, p, augmentAbility(augment), kitten);
        resolveTriggers(game);
        assertEquals(p.getCardsIn(ZoneType.Hand).size(), hand - 1 + 1, "the augment left the hand, a card was drawn");
    }

    @Test
    public void testAugmentingAnOpponentsHost() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Player opp = game.getPlayers().get(0);
        Card kitten = addCard("Adorable Kitten", opp);
        Card half = augment(game, p, "Half-Kitten, Half-", kitten);

        assertEquals(kitten.getController(), opp, "the host's controller controls the combined creature");
        assertEquals(half.getOwner(), p);

        game.getAction().destroy(kitten, null, true, null);
        game.getAction().checkStateEffects(true);
        assertTrue(opp.getCardsIn(ZoneType.Graveyard).anyMatch(c -> c.getName().equals("Adorable Kitten")));
        assertTrue(p.getCardsIn(ZoneType.Graveyard).anyMatch(c -> c.getName().equals("Half-Kitten, Half-")),
                "each card goes to its own owner's graveyard");
    }

    @Test
    public void testAugmentAloneOnTheBattlefieldGoesToTheGraveyard() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Card ninja = addCard("Ninja", p);
        game.getAction().checkStateEffects(true);
        assertEquals(ninja.getZone().getZoneType(), ZoneType.Graveyard);
    }

    @Test
    public void testMutateOntoACombinedCreature() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Card engine = addCard("Gnome-Made Engine", p);
        augment(game, p, "Serpentine", engine);

        Card gemrazer = addCardToZone("Gemrazer", p, ZoneType.Hand);
        SpellAbility mutate = gemrazer.getSpells().stream().filter(SpellAbility::isMutate).findFirst().orElseThrow();
        mutate.setActivatingPlayer(p);
        mutate.getTargets().add(engine);
        AbilityUtils.resolve(mutate);
        game.getAction().checkStateEffects(true);

        if (engine.getTopMergedCard() == gemrazer) {
            assertEquals(engine.getName(), "Gemrazer");
            assertEquals(engine.getNetPower(), 4, "mutated on top: Gemrazer's P/T, no augment bonus");
        } else {
            assertEquals(engine.getName(), "Serpentine Engine");
        }
        assertTrue(engine.getTriggers().stream().anyMatch(t -> t.getMode() == TriggerType.ChangesZone
                && "Land.YouCtrl".equals(t.getParam("ValidCard"))), "the combined pair's landfall ability stays");
    }

    @Test
    public void testFlickerReturnsTheCombinedCreature() {
        // Mark Rosewater (Blogatog): "Flicker it and the whole Host and Augment return connected as a singular creature."
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Card kitten = addCard("Adorable Kitten", p);
        Card half = augment(game, p, "Half-Kitten, Half-", kitten);

        Card cloudshift = addCardToZone("Cloudshift", p, ZoneType.Hand);
        cast(game, p, cloudshift.getFirstSpellAbility(), kitten);

        Card back = p.getCardsIn(ZoneType.Battlefield).stream()
                .filter(c -> c.getName().startsWith("Half-Kitten")).findFirst().orElse(null);
        assertNotNull(back, "the combined creature returned: " + p.getCardsIn(ZoneType.Battlefield));
        assertEquals(half.getZone().getZoneType(), ZoneType.Merged);
    }

    @Test
    public void testFlickerThatRemembersWhatChangedReturnsTheCombinedCreature() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Card kitten = addCard("Adorable Kitten", p);
        Card half = augment(game, p, "Half-Kitten, Half-", kitten);
        Card closet = addCard("Conjurer's Closet", p);
        SpellAbility flicker = closet.getTriggers().iterator().next().ensureAbility();
        cast(game, p, flicker, kitten);

        assertTrue(p.getCardsIn(ZoneType.Battlefield).anyMatch(c -> c.getName().startsWith("Half-Kitten")),
                "Conjurer's Closet: " + p.getCardsIn(ZoneType.Battlefield));
        assertEquals(half.getZone().getZoneType(), ZoneType.Merged);
    }

    @Test
    public void testTeachersPetCombinesFromTheLibrary() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        addCards("Plains", 3, p);
        addCardToZone("Robo-", p, ZoneType.Library);
        Card engine = addCard("Gnome-Made Engine", p);
        Card pet = addCard("Teacher's Pet", p);

        SpellAbility sa = pet.getSpellAbilities().stream().filter(s -> !s.isSpell()).findFirst().orElseThrow();
        resolve(game, p, sa, engine);
        assertEquals(engine.getName(), "Robo-Engine");
    }

    @Test
    public void testFlickerFromExileReturnsTheCombinedCreature() {
        // Ephemerate returns "Defined$ Remembered | Origin$ Exile", the known-origin path.
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Card kitten = addCard("Adorable Kitten", p);
        Card half = augment(game, p, "Half-Kitten, Half-", kitten);
        cast(game, p, addCardToZone("Ephemerate", p, ZoneType.Hand).getFirstSpellAbility(), kitten);

        assertTrue(p.getCardsIn(ZoneType.Battlefield).anyMatch(c -> c.getName().equals("Half-Kitten, Half-Kitten")),
                "Ephemerate: " + p.getCardsIn(ZoneType.Battlefield));
        assertEquals(half.getZone().getZoneType(), ZoneType.Merged);
    }

    @Test
    public void testExiledCombinedCreatureLeavesBothCards() {
        Game game = initAndCreateGame();
        Player p = game.getPlayers().get(1);
        Card kitten = addCard("Adorable Kitten", p);
        augment(game, p, "Half-Kitten, Half-", kitten);
        cast(game, p, addCardToZone("Swords to Plowshares", p, ZoneType.Hand).getFirstSpellAbility(), kitten);

        assertEquals(p.getCardsIn(ZoneType.Battlefield).size(), 0);
        assertEquals(p.getCardsIn(ZoneType.Exile).size(), 2, "both cards are exiled");
        assertEquals(p.getLife(), 20 + 2, "Swords gains the combined creature's power");
    }
}
