package com.facepayisland.core;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * SingleClassDexInspector 单元测试：
 * 内存构造合法标准最小 DEX（模拟任意混淆后类名/方法名的星流人脸控制器），
 * 验证单类字节码解析按中文常量、方法调用与 sput-wide 字段精确绑定。
 */
public class SingleClassDexInspectorTest {

    @Test
    public void resolvesObfuscatedAstraFaceControllerFromSyntheticDex() {
        byte[] dex = buildSyntheticAstraDex();

        List<SingleClassDexInspector.MethodProfile> profiles =
                SingleClassDexInspector.inspectSingleClass(dex, "Lzz9;");
        assertEquals(5, profiles.size());

        SingleClassDexInspector.AstraFaceBindingSpec spec =
                SingleClassDexInspector.resolveAstraFaceSpec(dex, "Lzz9;");
        assertNotNull(spec);
        assertTrue(spec.isCoreComplete());
        assertEquals("mStart", spec.startDetectingMethod);
        assertEquals("mOk", spec.onSuccessMethod);
        assertEquals("mFail", spec.onFailedMethod);
        assertEquals("mPref", spec.isPrefEnabledMethod);
        assertEquals("mDis", spec.isDisabledMethod);
        assertEquals("fHandle", spec.handleFieldName);

        // 不存在的类与坏 DEX 优雅返回 null/空
        assertNull(SingleClassDexInspector.resolveAstraFaceSpec(dex, "LnotExist;"));
        assertTrue(SingleClassDexInspector.inspectSingleClass(new byte[]{1, 2, 3}, "Lzz9;").isEmpty());
    }

    /**
     * 构造一个标准小端序 DEX 文件，包含目标类 Lzz9; 的 5 个方法：
     * - mStart(Z)V : const-string "正在识别人脸" + sput-wide fHandle (J)
     * - mOk()V     : const-string "已解锁"
     * - mFail()V   : const-string "未识别到人脸"
     * - mPref()Z   : const-string "face_island_enabled"
     * - mDis()Z    : invoke-static Lzz9;->mPref()Z
     */
    private static byte[] buildSyntheticAstraDex() {
        String[] strings = {
                "J",                    // 0
                "Lzz9;",                // 1
                "V",                    // 2
                "Z",                    // 3
                "face_island_enabled",  // 4
                "fHandle",              // 5
                "fTimestamp",           // 6
                "mDis",                 // 7
                "mFail",                // 8
                "mOk",                  // 9
                "mPref",                // 10
                "mStart",               // 11
                "已解锁",               // 12
                "未识别到人脸",          // 13
                "正在识别人脸"           // 14
        };
        // type_ids: 0->"J", 1->"Lzz9;", 2->"V", 3->"Z"
        int[] typeStrIdx = {0, 1, 2, 3};

        // 区域布局（112 字节头之后依次排布）
        int headerSize = 112;
        int stringIdsOff = headerSize;
        int typeIdsOff = stringIdsOff + strings.length * 4;
        int protoIdsOff = typeIdsOff + typeStrIdx.length * 4;
        int fieldIdsOff = protoIdsOff + 3 * 12;
        int methodIdsOff = fieldIdsOff + 2 * 8;             // 2 fields: fHandle(0), fTimestamp(1)
        int classDefsOff = methodIdsOff + 5 * 8;
        int dataStart = classDefsOff + 32;

        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int[] stringDataOffs = new int[strings.length];
        for (int i = 0; i < strings.length; i++) {
            stringDataOffs[i] = dataStart + data.size();
            byte[] utf = strings[i].getBytes(StandardCharsets.UTF_8);
            writeUleb(data, strings[i].length());
            data.write(utf, 0, utf.length);
            data.write(0);
        }

        // align 4 for type_list (proto 2: (Z)V)
        align4(data, dataStart);
        int paramListZOff = dataStart + data.size();
        writeU32(data, 1); // size = 1
        writeU16(data, 3); // type_idx 3 = "Z"
        align4(data, dataStart);

        // code_items for 5 methods:
        // m0: mDis()Z  -> invoke-static mPref (method_idx=3) + return
        int codeDis = writeCodeItem(data, dataStart, new int[]{
                0x0071, 0x0003, 0x0000, // invoke-static {}, method@3
                0x000F                  // return v0
        });
        // m1: mFail()V -> const-string "未识别到人脸" (str@13) + sget-wide fHandle(0) + return-void
        int codeFail = writeCodeItem(data, dataStart, new int[]{
                0x001A, 0x000D,         // const-string v0, str@13
                0x0061, 0x0000,         // sget-wide v0, field@0 (fHandle)
                0x000E                  // return-void
        });
        // m2: mOk()V   -> const-string "已解锁" (str@12) + sget-wide fHandle(0) + return-void
        int codeOk = writeCodeItem(data, dataStart, new int[]{
                0x001A, 0x000C,         // const-string v0, str@12
                0x0061, 0x0000,         // sget-wide v0, field@0 (fHandle)
                0x000E
        });
        // m3: mPref()Z -> const-string "face_island_enabled" (str@4) + return
        int codePref = writeCodeItem(data, dataStart, new int[]{
                0x001A, 0x0004,         // const-string v0, str@4
                0x000F
        });
        // m4: mStart(Z)V -> const-string "正在识别人脸" (str@14) + 先写时间戳 field@1 再写句柄 field@0
        int codeStart = writeCodeItem(data, dataStart, new int[]{
                0x001A, 0x000E,         // const-string v0, str@14
                0x0068, 0x0001,         // sput-wide v0, field@1 (fTimestamp, 干扰项)
                0x0068, 0x0000,         // sput-wide v0, field@0 (fHandle, 交集目标)
                0x000E
        });

        // class_data_item for Lzz9;
        int classDataOff = dataStart + data.size();
        writeUleb(data, 2); // static_fields = 2
        writeUleb(data, 0); // instance_fields = 0
        writeUleb(data, 5); // direct_methods = 5
        writeUleb(data, 0); // virtual_methods = 0
        // static fields 0, 1
        writeUleb(data, 0); writeUleb(data, 0x49);
        writeUleb(data, 1); writeUleb(data, 0x49);
        // 5 direct methods (method_idx 0..4, diff 0,1,1,1,1)
        int[] codeOffs = {codeDis, codeFail, codeOk, codePref, codeStart};
        for (int i = 0; i < 5; i++) {
            writeUleb(data, i == 0 ? 0 : 1);
            writeUleb(data, 0x09); // public static
            writeUleb(data, codeOffs[i]);
        }

        byte[] dataBytes = data.toByteArray();
        int totalSize = dataStart + dataBytes.length;
        byte[] dex = new byte[totalSize];

        // Header
        byte[] magic = "dex\n035\0".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(magic, 0, dex, 0, 8);
        putU32(dex, 32, totalSize);
        putU32(dex, 36, headerSize);
        putU32(dex, 40, 0x12345678);
        putU32(dex, 56, strings.length); putU32(dex, 60, stringIdsOff);
        putU32(dex, 64, typeStrIdx.length); putU32(dex, 68, typeIdsOff);
        putU32(dex, 72, 3); putU32(dex, 76, protoIdsOff);
        putU32(dex, 80, 2); putU32(dex, 84, fieldIdsOff);
        putU32(dex, 88, 5); putU32(dex, 92, methodIdsOff);
        putU32(dex, 96, 1); putU32(dex, 100, classDefsOff);

        // string_ids
        for (int i = 0; i < strings.length; i++) {
            putU32(dex, stringIdsOff + i * 4, stringDataOffs[i]);
        }
        // type_ids
        for (int i = 0; i < typeStrIdx.length; i++) {
            putU32(dex, typeIdsOff + i * 4, typeStrIdx[i]);
        }
        // proto_ids: 0 -> ()V, 1 -> ()Z, 2 -> (Z)V
        putU32(dex, protoIdsOff, 2); putU32(dex, protoIdsOff + 4, 2); putU32(dex, protoIdsOff + 8, 0);
        putU32(dex, protoIdsOff + 12, 3); putU32(dex, protoIdsOff + 16, 3); putU32(dex, protoIdsOff + 20, 0);
        putU32(dex, protoIdsOff + 24, 2); putU32(dex, protoIdsOff + 28, 2); putU32(dex, protoIdsOff + 32, paramListZOff);

        // field_ids: 0 -> Lzz9;.fHandle:J, 1 -> Lzz9;.fTimestamp:J
        putU16(dex, fieldIdsOff, 1); putU16(dex, fieldIdsOff + 2, 0); putU32(dex, fieldIdsOff + 4, 5);
        putU16(dex, fieldIdsOff + 8, 1); putU16(dex, fieldIdsOff + 10, 0); putU32(dex, fieldIdsOff + 12, 6);

        // method_ids: 0=mDis()Z, 1=mFail()V, 2=mOk()V, 3=mPref()Z, 4=mStart(Z)V
        int[][] mDefs = {{1, 1, 7}, {1, 0, 8}, {1, 0, 9}, {1, 1, 10}, {1, 2, 11}};
        for (int i = 0; i < mDefs.length; i++) {
            int off = methodIdsOff + i * 8;
            putU16(dex, off, mDefs[i][0]);
            putU16(dex, off + 2, mDefs[i][1]);
            putU32(dex, off + 4, mDefs[i][2]);
        }

        // class_def 0: Lzz9;
        putU32(dex, classDefsOff, 1);          // class_idx = 1 ("Lzz9;")
        putU32(dex, classDefsOff + 4, 1);      // access_flags = public
        putU32(dex, classDefsOff + 8, -1);     // NO_INDEX superclass
        putU32(dex, classDefsOff + 24, classDataOff);

        System.arraycopy(dataBytes, 0, dex, dataStart, dataBytes.length);
        return dex;
    }

    private static int writeCodeItem(ByteArrayOutputStream data, int base, int[] insns) {
        align4(data, base);
        int off = base + data.size();
        writeU16(data, 2); // registers_size
        writeU16(data, 1); // ins_size
        writeU16(data, 0); // outs_size
        writeU16(data, 0); // tries_size
        writeU32(data, 0); // debug_info_off
        writeU32(data, insns.length);
        for (int u : insns) {
            writeU16(data, u);
        }
        return off;
    }

    private static void align4(ByteArrayOutputStream out, int base) {
        while (((base + out.size()) & 3) != 0) out.write(0);
    }

    private static void writeUleb(ByteArrayOutputStream out, int v) {
        int val = v;
        do {
            int b = val & 0x7F;
            val >>>= 7;
            if (val != 0) b |= 0x80;
            out.write(b);
        } while (val != 0);
    }

    private static void writeU16(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }

    private static void writeU32(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    private static void putU16(byte[] buf, int off, int v) {
        buf[off] = (byte) (v & 0xFF);
        buf[off + 1] = (byte) ((v >>> 8) & 0xFF);
    }

    private static void putU32(byte[] buf, int off, int v) {
        buf[off] = (byte) (v & 0xFF);
        buf[off + 1] = (byte) ((v >>> 8) & 0xFF);
        buf[off + 2] = (byte) ((v >>> 16) & 0xFF);
        buf[off + 3] = (byte) ((v >>> 24) & 0xFF);
    }
}
