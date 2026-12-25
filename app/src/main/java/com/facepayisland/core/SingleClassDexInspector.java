package com.facepayisland.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 轻量级单类 DEX 字节码解析器（纯 Java，零 Android 依赖）。
 *
 * 用途（#34 / #35 跨版本自适应通道）：
 * 当星流版本升级导致 `by0` 内部方法名重新混淆时，仅对已通过 `getFaceLookProvider()`
 * 精准拿到的单个 `faceCtrlClass` 的 `class_def` 解析方法体 `const-string` / 方法调用 /
 * `sput-wide` 字段，不扫描全包（实测 < 2ms），按稳定中文常量与签名锚点绑定 4 态方法。
 */
public final class SingleClassDexInspector {

    public static final class MethodProfile {
        public final String name;
        public final String descriptor;
        public final Set<String> constStrings;
        public final Set<String> invokedOwnerMethods; // "Lowner;->name(desc)"
        public final Set<String> readStaticLongFields;
        public final Set<String> writtenStaticLongFields;

        public MethodProfile(String name, String descriptor,
                             Set<String> constStrings,
                             Set<String> invokedOwnerMethods,
                             Set<String> readStaticLongFields,
                             Set<String> writtenStaticLongFields) {
            this.name = name;
            this.descriptor = descriptor;
            this.constStrings = Collections.unmodifiableSet(constStrings);
            this.invokedOwnerMethods = Collections.unmodifiableSet(invokedOwnerMethods);
            this.readStaticLongFields = Collections.unmodifiableSet(readStaticLongFields);
            this.writtenStaticLongFields = Collections.unmodifiableSet(writtenStaticLongFields);
        }
    }

    public static final class AstraFaceBindingSpec {
        public final String startDetectingMethod; // (Z)V + "正在识别人脸"
        public final String onSuccessMethod;      // ()V  + "已解锁"
        public final String onFailedMethod;       // ()V  + "未识别到人脸"
        public final String isPrefEnabledMethod;  // ()Z  + "face_island_enabled"
        public final String isDisabledMethod;     // ()Z  + calls isPrefEnabledMethod
        public final String handleFieldName;      // startDetecting 内 sput-wide 的 long 字段（可选）

        public AstraFaceBindingSpec(String startDetectingMethod,
                                    String onSuccessMethod,
                                    String onFailedMethod,
                                    String isPrefEnabledMethod,
                                    String isDisabledMethod,
                                    String handleFieldName) {
            this.startDetectingMethod = startDetectingMethod;
            this.onSuccessMethod = onSuccessMethod;
            this.onFailedMethod = onFailedMethod;
            this.isPrefEnabledMethod = isPrefEnabledMethod;
            this.isDisabledMethod = isDisabledMethod;
            this.handleFieldName = handleFieldName;
        }

        public boolean isCoreComplete() {
            return startDetectingMethod != null
                    && onSuccessMethod != null
                    && onFailedMethod != null;
        }
    }

    private SingleClassDexInspector() {}

    /**
     * 仅解析 DEX 中 descriptor 等于 targetClassDescriptor（如 "Lby0;"）的单类全部方法特征。
     * 找不到或 DEX 格式不合法返回空列表，不抛异常。
     */
    public static List<MethodProfile> inspectSingleClass(byte[] dex, String targetClassDescriptor) {
        if (dex == null || dex.length < 112 || targetClassDescriptor == null) {
            return Collections.emptyList();
        }
        // 校验 "dex\n" 魔数
        if (dex[0] != 'd' || dex[1] != 'e' || dex[2] != 'x' || dex[3] != '\n') {
            return Collections.emptyList();
        }
        try {
            DexReader r = new DexReader(dex);
            int classDefSize = r.u32(96);
            int classDefOff = r.u32(100);
            if (classDefSize <= 0 || classDefOff <= 0) {
                return Collections.emptyList();
            }

            // 查找目标 class_def（只查描述符，零解析其他类）
            for (int i = 0; i < classDefSize; i++) {
                int base = classDefOff + i * 32;
                if (base + 32 > dex.length) break;
                int classIdx = r.u32(base);
                if (!targetClassDescriptor.equals(r.getType(classIdx))) {
                    continue;
                }
                int classDataOff = r.u32(base + 24);
                if (classDataOff <= 0 || classDataOff >= dex.length) {
                    return Collections.emptyList();
                }
                return parseClassMethods(r, targetClassDescriptor, classDataOff);
            }
        } catch (Throwable ignored) {
        }
        return Collections.emptyList();
    }

    /** 根据单类解析结果按 #34 实证锚点绑定星流人脸控制器方法。 */
    public static AstraFaceBindingSpec resolveAstraFaceSpec(byte[] dex, String targetClassDescriptor) {
        List<MethodProfile> methods = inspectSingleClass(dex, targetClassDescriptor);
        if (methods.isEmpty()) return null;

        String startMethod = null;
        String successMethod = null;
        String failMethod = null;
        String prefEnabledMethod = null;
        MethodProfile startProfile = null;
        MethodProfile successProfile = null;
        MethodProfile failProfile = null;

        for (MethodProfile mp : methods) {
            if ("(Z)V".equals(mp.descriptor) && mp.constStrings.contains("正在识别人脸")) {
                startMethod = mp.name;
                startProfile = mp;
            } else if ("()V".equals(mp.descriptor) && mp.constStrings.contains("已解锁")) {
                successMethod = mp.name;
                successProfile = mp;
            } else if ("()V".equals(mp.descriptor) && mp.constStrings.contains("未识别到人脸")) {
                failMethod = mp.name;
                failProfile = mp;
            } else if ("()Z".equals(mp.descriptor) && mp.constStrings.contains("face_island_enabled")) {
                prefEnabledMethod = mp.name;
            }
        }

        // 句柄字段定位：优先取 startDetecting 写入 且 onSuccess/onFailed 读取的交集（排除时间戳等普通 long 字段）
        String handleField = null;
        if (startProfile != null) {
            for (String candidate : startProfile.writtenStaticLongFields) {
                boolean readByOk = successProfile != null
                        && successProfile.readStaticLongFields.contains(candidate);
                boolean readByFail = failProfile != null
                        && failProfile.readStaticLongFields.contains(candidate);
                if (readByOk || readByFail) {
                    handleField = candidate;
                    break;
                }
            }
            if (handleField == null && !startProfile.writtenStaticLongFields.isEmpty()) {
                handleField = startProfile.writtenStaticLongFields.iterator().next();
            }
        }

        String disabledMethod = null;
        if (prefEnabledMethod != null) {
            String expectedCall = targetClassDescriptor + "->" + prefEnabledMethod + "()Z";
            for (MethodProfile mp : methods) {
                if ("()Z".equals(mp.descriptor)
                        && !prefEnabledMethod.equals(mp.name)
                        && mp.invokedOwnerMethods.contains(expectedCall)) {
                    disabledMethod = mp.name;
                    break;
                }
            }
        }

        AstraFaceBindingSpec spec = new AstraFaceBindingSpec(
                startMethod, successMethod, failMethod,
                prefEnabledMethod, disabledMethod, handleField);
        return spec.isCoreComplete() ? spec : null;
    }

    private static List<MethodProfile> parseClassMethods(DexReader r, String selfDesc, int classDataOff) {
        int[] cursor = new int[]{classDataOff};
        int staticFields = r.uleb(cursor);
        int instanceFields = r.uleb(cursor);
        int directMethods = r.uleb(cursor);
        int virtualMethods = r.uleb(cursor);

        // 跳过字段定义
        for (int i = 0; i < staticFields + instanceFields; i++) {
            r.uleb(cursor); // field_idx_diff
            r.uleb(cursor); // access_flags
        }

        List<MethodProfile> result = new ArrayList<>(directMethods + virtualMethods);
        readEncodedMethods(r, selfDesc, cursor, directMethods, result);
        readEncodedMethods(r, selfDesc, cursor, virtualMethods, result);
        return result;
    }

    private static void readEncodedMethods(DexReader r, String selfDesc,
                                           int[] cursor, int count,
                                           List<MethodProfile> out) {
        int methodIdx = 0;
        for (int i = 0; i < count; i++) {
            methodIdx += r.uleb(cursor);
            r.uleb(cursor); // access_flags
            int codeOff = r.uleb(cursor);

            String[] nameAndDesc = r.getMethodNameAndProto(methodIdx);
            if (nameAndDesc == null) continue;
            Set<String> strs = new LinkedHashSet<>();
            Set<String> calls = new LinkedHashSet<>();
            Set<String> longReads = new LinkedHashSet<>();
            Set<String> longWrites = new LinkedHashSet<>();
            if (codeOff > 0 && codeOff + 16 <= r.dex.length) {
                scanCodeItem(r, selfDesc, codeOff, strs, calls, longReads, longWrites);
            }
            out.add(new MethodProfile(nameAndDesc[0], nameAndDesc[1], strs, calls, longReads, longWrites));
        }
    }

    /** 精确按 Dalvik 指令宽度遍历 code_item，避免把立即数/payload 误判为 opcode。 */
    private static void scanCodeItem(DexReader r, String selfDesc, int codeOff,
                                     Set<String> strs, Set<String> calls,
                                     Set<String> longReads, Set<String> longWrites) {
        int insnsSize = r.u32(codeOff + 12);
        int insnsStart = codeOff + 16;
        if (insnsSize <= 0 || insnsStart + insnsSize * 2 > r.dex.length) return;

        int pc = 0;
        while (pc < insnsSize) {
            int unit0 = r.u16(insnsStart + pc * 2);
            int op = unit0 & 0xFF;

            // Pseudo-instruction payloads (packed-switch / sparse-switch / fill-array-data)
            if (op == 0x00 && unit0 != 0x0000) {
                int payloadUnits = payloadWidth(r, insnsStart, pc, unit0, insnsSize);
                pc += Math.max(1, payloadUnits);
                continue;
            }

            int width = dalvikInsnWidth(op);
            if (pc + width > insnsSize) break;

            if (op == 0x1A) { // const-string vAA, string@BBBB
                int sIdx = r.u16(insnsStart + (pc + 1) * 2);
                String s = r.getString(sIdx);
                if (s != null) strs.add(s);
            } else if (op == 0x1B) { // const-string/jumbo vAA, string@BBBBBBBB
                int sIdx = r.u32(insnsStart + (pc + 1) * 2);
                String s = r.getString(sIdx);
                if (s != null) strs.add(s);
            } else if ((op >= 0x6E && op <= 0x72) || (op >= 0x74 && op <= 0x78)) {
                // invoke-virtual / super / direct / static / interface (+ /range)
                int mIdx = r.u16(insnsStart + (pc + 1) * 2);
                String sig = r.getFullMethodSig(mIdx);
                if (sig != null) calls.add(sig);
            } else if (op == 0x61 || op == 0x68) { // sget-wide (0x61) / sput-wide (0x68)
                int fIdx = r.u16(insnsStart + (pc + 1) * 2);
                String[] fld = r.getFieldOwnerTypeName(fIdx);
                if (fld != null && selfDesc.equals(fld[0]) && "J".equals(fld[1])) {
                    if (op == 0x61) {
                        longReads.add(fld[2]);
                    } else {
                        longWrites.add(fld[2]);
                    }
                }
            }
            pc += width;
        }
    }

    private static int payloadWidth(DexReader r, int insnsStart, int pc, int ident, int insnsSize) {
        if (pc + 1 >= insnsSize) return 1;
        int size = r.u16(insnsStart + (pc + 1) * 2);
        if (ident == 0x0100) { // packed-switch-payload
            return 4 + size * 2;
        } else if (ident == 0x0200) { // sparse-switch-payload
            return 2 + size * 4;
        } else if (ident == 0x0300 && pc + 3 < insnsSize) { // fill-array-data-payload
            int elemWidth = size;
            int count = r.u32(insnsStart + (pc + 2) * 2);
            return 4 + (int) (((long) count * elemWidth + 1L) / 2L);
        }
        return 1;
    }

    /** 标准 Dalvik 字节码指令宽度表（单位：16-bit code unit）。 */
    private static int dalvikInsnWidth(int op) {
        if (op == 0x00 || op == 0x01 || op == 0x04 || op == 0x07
                || (op >= 0x0A && op <= 0x12)
                || op == 0x1D || op == 0x1E || op == 0x21
                || op == 0x27 || op == 0x28
                || (op >= 0x7B && op <= 0x8F)
                || (op >= 0xB0 && op <= 0xCF)) {
            return 1;
        }
        if (op == 0x02 || op == 0x05 || op == 0x08 || op == 0x13
                || op == 0x15 || op == 0x16 || op == 0x19 || op == 0x1A
                || op == 0x1C || op == 0x1F || op == 0x20 || op == 0x22
                || op == 0x23 || op == 0x29
                || (op >= 0x2D && op <= 0x6D)
                || (op >= 0x90 && op <= 0xAF)
                || (op >= 0xD0 && op <= 0xE2)) {
            return 2;
        }
        if (op == 0x03 || op == 0x06 || op == 0x09 || op == 0x14
                || op == 0x17 || op == 0x1B || op == 0x24 || op == 0x25
                || op == 0x26 || op == 0x2A || op == 0x2B || op == 0x2C
                || (op >= 0x6E && op <= 0x72)
                || (op >= 0x74 && op <= 0x78)
                || op == 0xFC || op == 0xFD) {
            return 3;
        }
        if (op == 0xFA || op == 0xFB) { // invoke-polymorphic (/range)
            return 4;
        }
        if (op == 0xFE || op == 0xFF) { // const-method-handle / const-method-type
            return 2;
        }
        if (op == 0x18) { // const-wide (51l)
            return 5;
        }
        return 1;
    }

    private static final class DexReader {
        final byte[] dex;
        final int stringIdsSize, stringIdsOff;
        final int typeIdsSize, typeIdsOff;
        final int protoIdsSize, protoIdsOff;
        final int fieldIdsSize, fieldIdsOff;
        final int methodIdsSize, methodIdsOff;
        final Map<Integer, String> strCache = new HashMap<>();

        DexReader(byte[] dex) {
            this.dex = dex;
            this.stringIdsSize = u32(56);
            this.stringIdsOff = u32(60);
            this.typeIdsSize = u32(64);
            this.typeIdsOff = u32(68);
            this.protoIdsSize = u32(72);
            this.protoIdsOff = u32(76);
            this.fieldIdsSize = u32(80);
            this.fieldIdsOff = u32(84);
            this.methodIdsSize = u32(88);
            this.methodIdsOff = u32(92);
        }

        int u16(int off) {
            return (dex[off] & 0xFF) | ((dex[off + 1] & 0xFF) << 8);
        }

        int u32(int off) {
            return (dex[off] & 0xFF)
                    | ((dex[off + 1] & 0xFF) << 8)
                    | ((dex[off + 2] & 0xFF) << 16)
                    | ((dex[off + 3] & 0xFF) << 24);
        }

        int uleb(int[] cursor) {
            int p = cursor[0];
            int result = 0;
            int shift = 0;
            while (p < dex.length) {
                int b = dex[p++] & 0xFF;
                result |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) break;
                shift += 7;
            }
            cursor[0] = p;
            return result;
        }

        String getString(int idx) {
            if (idx < 0 || idx >= stringIdsSize) return null;
            String cached = strCache.get(idx);
            if (cached != null) return cached;
            int dataOff = u32(stringIdsOff + idx * 4);
            if (dataOff <= 0 || dataOff >= dex.length) return null;
            int[] c = new int[]{dataOff};
            uleb(c); // utf16_size
            int start = c[0];
            int end = start;
            while (end < dex.length && dex[end] != 0) end++;
            String s = new String(dex, start, end - start, StandardCharsets.UTF_8);
            strCache.put(idx, s);
            return s;
        }

        String getType(int idx) {
            if (idx < 0 || idx >= typeIdsSize) return null;
            int strIdx = u32(typeIdsOff + idx * 4);
            return getString(strIdx);
        }

        String getProto(int idx) {
            if (idx < 0 || idx >= protoIdsSize) return null;
            int base = protoIdsOff + idx * 12;
            int retIdx = u32(base + 4);
            int paramsOff = u32(base + 8);
            StringBuilder sb = new StringBuilder("(");
            if (paramsOff > 0 && paramsOff + 4 <= dex.length) {
                int n = u32(paramsOff);
                for (int i = 0; i < n; i++) {
                    int tIdx = u16(paramsOff + 4 + i * 2);
                    String t = getType(tIdx);
                    if (t != null) sb.append(t);
                }
            }
            sb.append(')');
            String ret = getType(retIdx);
            if (ret != null) sb.append(ret);
            return sb.toString();
        }

        String[] getMethodNameAndProto(int idx) {
            if (idx < 0 || idx >= methodIdsSize) return null;
            int base = methodIdsOff + idx * 8;
            int protoIdx = u16(base + 2);
            int nameIdx = u32(base + 4);
            String name = getString(nameIdx);
            String proto = getProto(protoIdx);
            return (name != null && proto != null) ? new String[]{name, proto} : null;
        }

        String getFullMethodSig(int idx) {
            if (idx < 0 || idx >= methodIdsSize) return null;
            int base = methodIdsOff + idx * 8;
            int clsIdx = u16(base);
            int protoIdx = u16(base + 2);
            int nameIdx = u32(base + 4);
            String cls = getType(clsIdx);
            String name = getString(nameIdx);
            String proto = getProto(protoIdx);
            return (cls != null && name != null && proto != null)
                    ? cls + "->" + name + proto : null;
        }

        String[] getFieldOwnerTypeName(int idx) {
            if (idx < 0 || idx >= fieldIdsSize) return null;
            int base = fieldIdsOff + idx * 8;
            int clsIdx = u16(base);
            int typeIdx = u16(base + 2);
            int nameIdx = u32(base + 4);
            String cls = getType(clsIdx);
            String type = getType(typeIdx);
            String name = getString(nameIdx);
            return (cls != null && type != null && name != null)
                    ? new String[]{cls, type, name} : null;
        }
    }
}
