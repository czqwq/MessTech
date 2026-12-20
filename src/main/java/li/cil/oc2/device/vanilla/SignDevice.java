/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;
import java.util.Arrays;

import net.minecraft.tileentity.TileEntitySign;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.MachineHost;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "SIGN")
public final class SignDevice extends VanillaDevice<TileEntitySign> {

    private static final int LINE_COUNT = 4;
    // OC2 SignDevice uses 90 pixels divided by a 7-pixel widest glyph.
    private static final int MAX_LINE_LENGTH = 90 / 7;

    SignDevice(MachineHost host, TileEntitySign sign, ForgeDirection side) {
        super(host, sign, side);
    }

    @RpcMethod(parameters = "side")
    public String[] getText(String side) {
        boolean front = isFront(side);
        TileEntitySign sign = tile();
        return front ? sign.signText.clone() : new String[] { "", "", "", "" };
    }

    @RpcMethod(
        parameters = { "side", "lines" },
        description = "Minecraft 1.7.10 signs can display text on the front only.")
    public void setText(String side, String[] lines) {
        requireFront(isFront(side));
        if (lines == null || lines.length > LINE_COUNT) throw new IllegalArgumentException("expected up to 4 lines");
        String[] result = { "", "", "", "" };
        for (int i = 0; i < lines.length; i++) result[i] = validate(lines[i]);
        TileEntitySign sign = tile();
        if (Arrays.equals(sign.signText, result)) return;
        System.arraycopy(result, 0, sign.signText, 0, LINE_COUNT);
        markChanged(sign);
    }

    @RpcMethod(parameters = "side")
    public String getColor(String side) {
        isFront(side);
        tile();
        return "black";
    }

    @RpcMethod(parameters = "side")
    public boolean isGlowing(String side) {
        isFront(side);
        tile();
        return false;
    }

    @RpcMethod
    public boolean isReadonly() {
        // Vanilla has no waxed signs. TileEntitySign.func_145914_a controls the placement GUI only.
        tile();
        return false;
    }

    @IOCallback(1)
    public void getLine(IOInputStream in, IOOutputStream out) throws IOException {
        boolean front = isFront(in.readU8());
        int line = checkLine(in.readU8());
        TileEntitySign sign = tile();
        if (front) writeText(out, sign.signText[line]);
    }

    @IOCallback(2)
    public void setLine(IOInputStream in) throws IOException {
        requireFront(isFront(in.readU8()));
        int line = checkLine(in.readU8());
        String text = validate(in.readString());
        TileEntitySign sign = tile();
        if (text.equals(sign.signText[line])) return;
        sign.signText[line] = text;
        markChanged(sign);
    }

    @IOCallback(3)
    public void getColor(IOInputStream in, IOOutputStream out) throws IOException {
        isFront(in.readU8());
        tile();
        out.writeU8(15);
    }

    @IOCallback(4)
    public void isGlowing(IOInputStream in, IOOutputStream out) throws IOException {
        isFront(in.readU8());
        tile();
        out.writeU8(0);
    }

    @IOCallback(5)
    public void isReadonly(IOOutputStream out) throws IOException {
        out.writeU8(isReadonly() ? 1 : 0);
    }

    private static boolean isFront(String side) {
        if ("front".equals(side)) return true;
        if ("back".equals(side)) return false;
        throw new IllegalArgumentException("side must be front or back");
    }

    private static boolean isFront(int side) {
        if (side > 1) throw new IllegalArgumentException("side must be 0 or 1");
        return side == 0;
    }

    private static void requireFront(boolean front) {
        if (!front) throw new IllegalStateException("legacy signs have no writable back");
    }

    private static int checkLine(int line) {
        if (line >= LINE_COUNT) throw new IllegalArgumentException("line must be 0 to 3");
        return line;
    }

    static String validate(String line) {
        if (line == null) throw new IllegalArgumentException("line must be text");
        if (line.length() > MAX_LINE_LENGTH) throw new IllegalArgumentException("line is longer than 12 characters");
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c < ' ' || c > '~') throw new IllegalArgumentException("expected printable ASCII");
        }
        return line;
    }
}
