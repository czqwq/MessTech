package com.MessTech.common.machine.AIC.assembly;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.zip.GZIPInputStream;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;

/** Clipboard workflow exchange; imported steps must resolve against this server's recipe registry. */
public final class AssemblyWorkflowTransfer {

    private static final String PREFIX = "AIC1:";
    public static final int MAX_TEXT = 30000;
    private static final int MAX_BYTES = 1024 * 1024;

    private AssemblyWorkflowTransfer() {}

    public record Imported(AssemblyWorkflow workflow, String items, String fluids) {}

    public static String exportWorkflow(AssemblyWorkflow workflow, String items, String fluids) {
        workflow.compile();
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            var tag = workflow.write();
            tag.setString("patternItemOutputs", items);
            tag.setString("patternFluidOutputs", fluids);
            CompressedStreamTools.writeCompressed(tag, bytes);
            String text = PREFIX + Base64.getEncoder()
                .encodeToString(bytes.toByteArray());
            if (text.length() > MAX_TEXT) throw new IllegalArgumentException("workflow too large");
            return text;
        } catch (IOException invalid) {
            throw new IllegalArgumentException("workflow export", invalid);
        }
    }

    public static Imported importWorkflow(String text) {
        text = text.trim();
        if (!text.startsWith(PREFIX) || text.length() > MAX_TEXT) throw new IllegalArgumentException("workflow code");
        byte[] bytes = Base64.getDecoder()
            .decode(text.substring(PREFIX.length()));
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
            byte[] data = gzip.readNBytes(MAX_BYTES + 1);
            if (data.length > MAX_BYTES) throw new IllegalArgumentException("workflow too large");
            var tag = CompressedStreamTools
                .func_152456_a(new DataInputStream(new ByteArrayInputStream(data)), new NBTSizeTracker(MAX_BYTES * 8L));
            AssemblyWorkflow workflow = AssemblyWorkflow.read(tag);
            workflow.name = workflow.name.substring(0, Math.min(40, workflow.name.length()));
            workflow.omitReusableInputs = true;
            workflow.netSettlement = true;
            workflow.published = false;
            workflow.compile();
            String items = tag.getString("patternItemOutputs");
            String fluids = tag.getString("patternFluidOutputs");
            if (items.length() > 256 || fluids.length() > 256) throw new IllegalArgumentException("output selectors");
            return new Imported(workflow, items, fluids);
        } catch (IOException invalid) {
            throw new IllegalArgumentException("workflow import", invalid);
        }
    }
}
