package com.trazo.game;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RulesTest {
 @Test void earlyScoresHigher(){assertTrue(Rules.points(2000,30000)>Rules.points(15000,30000));}
 @Test void timeoutIsZero(){assertEquals(0,Rules.points(30000,30000));assertEquals(0,Rules.points(31000,30000));}
 @Test void validRange(){assertEquals(1000,Rules.points(0,30000));assertEquals(100,Rules.points(29999,30000));}
 @Test
    void confidenceMatters() {
        assertTrue(Rules.correct("star", "star", 0));
        assertTrue(Rules.correct("star", "star", 0.05));
        assertTrue(Rules.correct("star", "star", 0.21));
        assertTrue(Rules.correct("star", "star", 1));

        assertFalse(Rules.correct("star", "fish", 0.99));
        assertFalse(Rules.correct("star", "star", -0.1));
        assertFalse(Rules.correct("star", "star", 1.01));
        assertFalse(Rules.correct("star", "star", Double.NaN));
    }
 @Test void labelsNormalize(){assertTrue(Rules.correct("traffic light"," TRAFFIC_LIGHT ",.8));}
 @Test void invalidConfidence(){assertFalse(Rules.correct("cat","cat",Double.NaN));assertFalse(Rules.correct("cat","cat",1.1));}
}
