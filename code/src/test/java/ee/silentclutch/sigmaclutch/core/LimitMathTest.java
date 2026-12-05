package ee.silentclutch.sigmaclutch.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LimitMathTest {
    @Test void partialAllowanceUsesSmallestRemainingLimit() {
        assertEquals(2, LimitMath.allowed(10, 7, 2, 20));
    }
    @Test void exhaustedLimitBlocks() {
        assertEquals(0, LimitMath.allowed(5, 0, 10));
    }
    @Test void requestIsNeverIncreased() {
        assertEquals(3, LimitMath.allowed(3, 10, 9));
    }
    @Test void chanceIsClamped() {
        assertEquals(100, LimitMath.clampChance(150));
        assertEquals(0, LimitMath.clampChance(-5));
    }
}
