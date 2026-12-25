package com.facepayisland.ui;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * AstraFlowFaceBridge 零混淆反射锚点与运行期门控/降级契约单测。
 */
public class AstraFlowFaceBridgeTest {

    public enum MockDisplayMode {
        CARD_THEN_CAPSULE,
        CAPSULE_ONLY,
        CARD_ONLY
    }

    public enum MockResultState {
        SUCCESS,
        FAILED,
        ENDED
    }

    public interface MockK71 {
        Object Il_l0();
    }

    public static abstract class MockCallableBase {
        public final String nameField;
        protected MockCallableBase(String nameField) {
            this.nameField = nameField;
        }
    }

    public static final class MockKeyguardProvider extends MockCallableBase implements MockK71 {
        public static boolean locked = false;

        public MockKeyguardProvider() {
            super("isKeyguardShowing");
        }

        @Override
        public Object Il_l0() {
            return locked;
        }
    }

    /** 模拟星流 FaceLook (ax0)，含 final displayMode 实例字段。 */
    public static final class FakeLook {
        public final MockDisplayMode lOo1o;
        public final int cardWidthDp = 120;

        public FakeLook(MockDisplayMode mode) {
            this.lOo1o = mode;
        }
    }

    public static final class FakeLookProvider implements MockK71 {
        public FakeLook cachedLook;

        public FakeLookProvider(FakeLook look) {
            this.cachedLook = look;
        }

        @Override
        public Object Il_l0() {
            return cachedLook;
        }
    }

    /** 模拟星流重混淆后的任意人脸控制器静态结构。 */
    public static final class FakeAstraController {
        public static MockDisplayMode displayMode = MockDisplayMode.CARD_THEN_CAPSULE;
        public static MockResultState resultState = null;
        public static volatile long handle = 42L;
        public static volatile boolean activeFlag = false;
        public static volatile Object scheduler = new Object();
        public static final MockKeyguardProvider keyguardProvider = new MockKeyguardProvider();
        public static volatile MockK71 lookProvider =
                new FakeLookProvider(new FakeLook(MockDisplayMode.CAPSULE_ONLY));

        public static boolean disabled = false;
        public static boolean throwInStart = false;
        public static int startCount = 0;
        public static int okCount = 0;
        public static int failCount = 0;
        public static int lastCancelCode = -1;
        public static MockDisplayMode capturedModeInStart = null;
        public static boolean lastExpanded = false;

        public static void mStart(boolean force) {
            startCount++;
            FakeLook look = (FakeLook) lookProvider.Il_l0();
            displayMode = look.lOo1o;
            capturedModeInStart = displayMode;
            lastExpanded = (displayMode != MockDisplayMode.CAPSULE_ONLY);
            if (throwInStart) {
                throw new IllegalStateException("simulated start boom");
            }
        }
        public static void mOk() { okCount++; }
        public static void mFail() { failCount++; }
        public static void mCancel(Integer code) { lastCancelCode = code == null ? -99 : code; }
        public static boolean mDisabled() { return disabled; }
    }

    @Before
    public void resetFake() {
        FakeAstraController.displayMode = MockDisplayMode.CARD_THEN_CAPSULE;
        FakeAstraController.resultState = null;
        FakeAstraController.handle = 42L;
        FakeAstraController.activeFlag = false;
        FakeAstraController.scheduler = new Object();
        FakeAstraController.lookProvider =
                new FakeLookProvider(new FakeLook(MockDisplayMode.CAPSULE_ONLY));
        FakeAstraController.disabled = false;
        FakeAstraController.throwInStart = false;
        FakeAstraController.startCount = 0;
        FakeAstraController.okCount = 0;
        FakeAstraController.failCount = 0;
        FakeAstraController.lastCancelCode = -1;
        FakeAstraController.capturedModeInStart = null;
        FakeAstraController.lastExpanded = false;
        MockKeyguardProvider.locked = false;
    }

    @Test
    public void reflectionAnchorsLocateCancelDisplayModeAndObfuscatedKeyguardProvider() throws Exception {
        Method cancelM = AstraFlowFaceBridge.findUniqueStaticCancelMethod(FakeAstraController.class);
        assertNotNull(cancelM);
        assertEquals("mCancel", cancelM.getName());

        Field modeF = AstraFlowFaceBridge.findDisplayModeEnumField(FakeAstraController.class);
        assertNotNull(modeF);
        assertEquals("displayMode", modeF.getName());

        Field kgF = AstraFlowFaceBridge.findKeyguardProviderField(FakeAstraController.class);
        assertNotNull(kgF);
        assertEquals("keyguardProvider", kgF.getName());

        Method invoker = AstraFlowFaceBridge.findFunction0Invoker(MockKeyguardProvider.class);
        assertNotNull(invoker);
        assertEquals("Il_l0", invoker.getName());
    }

    @Test
    public void switchesCardThenCapsuleToCardOnlyButRespectsCapsuleOnly() throws Exception {
        AstraFlowFaceBridge.Binding b = buildFakeBinding();

        // CARD_THEN_CAPSULE -> 临时切换为 CARD_ONLY 消除锁头违和感
        FakeAstraController.displayMode = MockDisplayMode.CARD_THEN_CAPSULE;
        AstraFlowFaceBridge.maybeSwitchCardOnlyForThisSession(b);
        assertEquals(MockDisplayMode.CARD_ONLY, FakeAstraController.displayMode);

        // CAPSULE_ONLY -> 严格尊重用户选择，不覆盖
        FakeAstraController.displayMode = MockDisplayMode.CAPSULE_ONLY;
        AstraFlowFaceBridge.maybeSwitchCardOnlyForThisSession(b);
        assertEquals(MockDisplayMode.CAPSULE_ONLY, FakeAstraController.displayMode);
    }

    @Test
    public void detectsKeyguardDisabledSchedulerNullAndSessionBusy() throws Exception {
        AstraFlowFaceBridge.Binding b = buildFakeBinding();

        // 锁屏检测（走混淆的 Function0.Il_l0）
        assertFalse(AstraFlowFaceBridge.isAstraKeyguardShowing(b));
        MockKeyguardProvider.locked = true;
        assertTrue(AstraFlowFaceBridge.isAstraKeyguardShowing(b));
        MockKeyguardProvider.locked = false;

        // 禁用或调度器为空 -> 降级触发条件
        assertFalse(AstraFlowFaceBridge.isAstraFaceDisabled(b));
        FakeAstraController.disabled = true;
        assertTrue(AstraFlowFaceBridge.isAstraFaceDisabled(b));
        FakeAstraController.disabled = false;
        FakeAstraController.scheduler = null;
        assertTrue(AstraFlowFaceBridge.isAstraFaceDisabled(b));
        FakeAstraController.scheduler = new Object();

        // 星流活跃会话忙判定（锁屏优先互斥）
        assertFalse(AstraFlowFaceBridge.isAstraFaceSessionBusy(b));
        FakeAstraController.activeFlag = true;
        assertTrue(AstraFlowFaceBridge.isAstraFaceSessionBusy(b));
        FakeAstraController.activeFlag = false;
        FakeAstraController.resultState = MockResultState.SUCCESS;
        assertTrue(AstraFlowFaceBridge.isAstraFaceSessionBusy(b));

        // 并发归属判定：仅非本模块自有会话忙时避让；自有会话（重试或触发源 A 抢占 B）允许无缝接管
        assertTrue(AstraFlowFaceBridge.shouldYieldToBusyAstraSession(false, true));
        assertFalse(AstraFlowFaceBridge.shouldYieldToBusyAstraSession(true, true));
        assertFalse(AstraFlowFaceBridge.shouldYieldToBusyAstraSession(false, false));
    }

    @Test
    public void proxyForcesCardOnlyExpansionDuringStartAndRestoresOnNormalAndExceptionExit() throws Throwable {
        Field modeF = AstraFlowFaceBridge.findDisplayModeEnumField(FakeAstraController.class);
        Field[] pair = AstraFlowFaceBridge.resolveLookProviderAndModeField(
                FakeAstraController.class, modeF);
        assertNotNull("Must dynamically resolve lookProvider & FakeLook.lOo1o", pair);
        assertEquals("lookProvider", pair[0].getName());
        assertEquals("lOo1o", pair[1].getName());

        AstraFlowFaceBridge.Binding b = buildFakeBinding(pair[0], pair[1]);
        MockK71 origProvider = FakeAstraController.lookProvider;
        FakeLook origLook = ((FakeLookProvider) origProvider).cachedLook;
        assertEquals(MockDisplayMode.CAPSULE_ONLY, origLook.lOo1o);

        // 1. 正常调用：mStart(true) 内同步读取到 CARD_ONLY 且 expanded == true
        AstraFlowFaceBridge.invokeStartWithCardOnlyProxy(b);
        assertEquals(MockDisplayMode.CARD_ONLY, FakeAstraController.capturedModeInStart);
        assertTrue("Payment must expand to FACE_CARD even when user sets capsule_only",
                FakeAstraController.lastExpanded);
        assertEquals(MockDisplayMode.CARD_ONLY, FakeAstraController.displayMode);

        // finally 双还原验证：provider 与 origLook.lOo1o 100% 恢复原值 CAPSULE_ONLY
        assertSame(origProvider, FakeAstraController.lookProvider);
        assertEquals(MockDisplayMode.CAPSULE_ONLY, origLook.lOo1o);

        // 2. 异常路径：mStart(true) 抛出异常时，finally 依然 100% 双还原且原样重抛
        FakeAstraController.throwInStart = true;
        try {
            AstraFlowFaceBridge.invokeStartWithCardOnlyProxy(b);
            fail("Expected IllegalStateException");
        } catch (IllegalStateException expected) {
            assertEquals("simulated start boom", expected.getMessage());
        }
        assertSame(origProvider, FakeAstraController.lookProvider);
        assertEquals(MockDisplayMode.CAPSULE_ONLY, origLook.lOo1o);
    }

    private static AstraFlowFaceBridge.Binding buildFakeBinding() throws Exception {
        return buildFakeBinding(null, null);
    }

    private static AstraFlowFaceBridge.Binding buildFakeBinding(
            Field lookProviderF, Field lookModeF) throws Exception {
        return new AstraFlowFaceBridge.Binding(
                AstraFlowFaceBridge.ResolveMode.NATIVE_ASTRAFLOW_DYNAMIC,
                FakeAstraController.class,
                FakeAstraController.class.getDeclaredMethod("mStart", boolean.class),
                FakeAstraController.class.getDeclaredMethod("mOk"),
                FakeAstraController.class.getDeclaredMethod("mFail"),
                FakeAstraController.class.getDeclaredMethod("mCancel", Integer.class),
                FakeAstraController.class.getDeclaredMethod("mDisabled"),
                null,
                FakeAstraController.class.getDeclaredField("displayMode"),
                FakeAstraController.class.getDeclaredField("handle"),
                FakeAstraController.class.getDeclaredField("activeFlag"),
                FakeAstraController.class.getDeclaredField("resultState"),
                FakeAstraController.class.getDeclaredField("scheduler"),
                FakeAstraController.class.getDeclaredField("keyguardProvider"),
                lookProviderF,
                lookModeF
        );
    }
}
