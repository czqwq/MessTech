package com.MessTech.common.conduit;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraftforge.common.util.ForgeDirection;

import com.enderio.core.common.util.DyeColor;

import crazypants.enderio.conduit.AbstractConduitNetwork;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.aspects.IAspectContainer;
import thaumcraft.api.aspects.IEssentiaTransport;
import thaumcraft.common.tiles.TileTubeFilter;

/** Shared ingress budget across all aspects, colors and input ports; buffered transfers are charged only once. */
public class MTEssentiaConduitNetwork extends AbstractConduitNetwork<MTEnderEssentiaConduit, MTEnderEssentiaConduit> {

    private long lastTick = Long.MIN_VALUE;
    private long allowanceTick = Long.MIN_VALUE;
    private int remainingAllowance;
    private int cursor;
    private boolean transferring;

    public MTEssentiaConduitNetwork() {
        super(MTEnderEssentiaConduit.class, MTEnderEssentiaConduit.class);
    }

    @Override
    public void addConduit(MTEnderEssentiaConduit conduit) {
        super.addConduit(conduit);
        // Ender IO may attach a new member to an existing network without rebuilding it.
        invalidateAllowance();
    }

    void invalidateAllowance() {
        allowanceTick = Long.MIN_VALUE;
    }

    public int extractionAllowance() {
        if (conduits.isEmpty()) return 0;
        long tick = conduits.get(0)
            .getBundle()
            .getWorld()
            .getTotalWorldTime();
        if (allowanceTick != tick) {
            allowanceTick = tick;
            remainingAllowance = MTEnderEssentiaConduit.MAX_EXTRACT_PER_TICK;
            for (MTEnderEssentiaConduit conduit : conduits) {
                if (conduit.extractionTick != tick) continue;
                remainingAllowance = Math.max(0, remainingAllowance - conduit.extractedThisTick);
                if (remainingAllowance == 0) break;
            }
        }
        return remainingAllowance;
    }

    private void record(MTEnderEssentiaConduit inlet, int amount) {
        if (amount <= 0) return;
        // store() already marked this inlet dirty. Stale counters on idle conduits can be ignored.
        if (inlet.extractionTick != allowanceTick) {
            inlet.extractionTick = allowanceTick;
            inlet.extractedThisTick = 0;
        }
        inlet.extractedThisTick += amount;
        remainingAllowance -= amount;
    }

    /** Native TC pushes share exactly the same budget as our active extraction. */
    public int accept(MTEnderEssentiaConduit inlet, ForgeDirection face, Aspect aspect, int amount) {
        if (transferring || amount <= 0 || !inlet.allows(face, aspect, true)) return 0;
        int accepted = inlet.store(aspect, Math.min(amount, extractionAllowance()), inlet.port(face).inputColor);
        if (accepted > 0) record(inlet, accepted);
        return accepted;
    }

    public Aspect available(MTEnderEssentiaConduit outlet, ForgeDirection face, Aspect preferred) {
        DyeColor color = outlet.port(face).outputColor;
        for (MTEnderEssentiaConduit conduit : conduits) {
            Map<Aspect, Integer> contents = conduit.buffer.get(color);
            if (contents == null) continue;
            for (Aspect aspect : contents.keySet()) {
                if ((preferred == null || preferred == aspect) && outlet.allows(face, aspect, false)) return aspect;
            }
        }
        return null;
    }

    public int stored(MTEnderEssentiaConduit outlet, ForgeDirection face, Aspect aspect) {
        long total = 0;
        for (MTEnderEssentiaConduit conduit : conduits) total += conduit.stored(aspect, outlet.port(face).outputColor);
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    public int take(MTEnderEssentiaConduit outlet, ForgeDirection face, Aspect aspect, int amount) {
        if (transferring || amount <= 0 || !outlet.allows(face, aspect, false)) return 0;
        int remaining = amount;
        DyeColor color = outlet.port(face).outputColor;
        for (MTEnderEssentiaConduit conduit : conduits) {
            remaining -= conduit.remove(aspect, remaining, color);
            if (remaining == 0) break;
        }
        return amount - remaining;
    }

    /** Only real downstream requests and whitelists request missing types from demand-driven providers. */
    private Set<Aspect> demand(MTEnderEssentiaConduit inlet, ForgeDirection face) {
        Set<Aspect> result = new LinkedHashSet<>();
        MTEssentiaPortSettings input = inlet.port(face);
        if (!input.inputBlacklist) {
            for (Aspect aspect : input.input) if (aspect != null) result.add(aspect);
        }
        for (MTEnderEssentiaConduit outlet : conduits) {
            for (ForgeDirection dir : outlet.getExternalConnections()) {
                if (!outlet.accepts(dir, false) || outlet.port(dir).outputColor != input.inputColor) continue;
                IEssentiaTransport target = outlet.neighbour(dir);
                if (target == null || !target.canInputFrom(dir.getOpposite())) continue;
                Aspect requested = target.getSuctionType(dir.getOpposite());
                if (requested != null) result.add(requested);
                MTEssentiaPortSettings output = outlet.port(dir);
                if (!output.outputBlacklist) {
                    for (Aspect aspect : output.output) if (aspect != null) result.add(aspect);
                }
            }
        }
        result.removeIf(aspect -> !inlet.allows(face, aspect, true) || !hasReceiver(aspect, input.inputColor));
        return result;
    }

    public Aspect requested(MTEnderEssentiaConduit inlet, ForgeDirection face) {
        if (inlet.space() <= 0 || extractionAllowance() <= 0) return null;
        List<Aspect> types = new ArrayList<>(demand(inlet, face));
        return types.isEmpty() ? null : types.get(Math.floorMod(cursor, types.size()));
    }

    @Override
    public void doNetworkTick() {
        if (conduits.isEmpty()) return;
        long now = conduits.get(0)
            .getBundle()
            .getWorld()
            .getTotalWorldTime();
        if (now == lastTick || transferring) return;
        lastTick = now;
        List<MTEnderEssentiaConduit> ordered = new ArrayList<>(conduits);
        int start = Math.floorMod(cursor++, ordered.size());
        transferring = true;
        try {
            for (int i = 0; i < ordered.size(); i++) {
                MTEnderEssentiaConduit conduit = ordered.get((start + i) % ordered.size());
                for (DyeColor color : new ArrayList<>(conduit.buffer.keySet())) {
                    for (Aspect aspect : new ArrayList<>(
                        conduit.buffer.get(color)
                            .keySet()))
                        deliver(conduit, aspect, color);
                }
                Set<ForgeDirection> external = conduit.getExternalConnections();
                if (external.isEmpty()) continue;
                for (int d = 0; d < ForgeDirection.VALID_DIRECTIONS.length; d++) {
                    ForgeDirection dir = ForgeDirection.VALID_DIRECTIONS[Math
                        .floorMod(d + cursor, ForgeDirection.VALID_DIRECTIONS.length)];
                    if (!external.contains(dir) || !conduit.accepts(dir, true)) continue;
                    if (conduit.space() <= 0 || extractionAllowance() <= 0) break;
                    IEssentiaTransport source = conduit.neighbour(dir);
                    ForgeDirection face = dir.getOpposite();
                    if (source == null || !source.canOutputTo(face)
                        || !conduit.inputEnabled(dir)
                        || source.getSuctionAmount(face) >= MTEnderEssentiaConduit.SUCTION
                        || source.getMinimumSuction() > MTEnderEssentiaConduit.SUCTION) continue;
                    DyeColor color = conduit.port(dir).inputColor;
                    Set<Aspect> candidates = demand(conduit, dir);
                    Aspect reported = source.getEssentiaType(face);
                    if (reported != null) candidates.add(reported);
                    if (source instanceof IAspectContainer) {
                        AspectList aspects = ((IAspectContainer) source).getAspects();
                        if (aspects != null) {
                            for (Aspect aspect : aspects.getAspects()) if (aspect != null) candidates.add(aspect);
                        }
                    }
                    List<Aspect> types = new ArrayList<>(candidates);
                    for (int a = 0; a < types.size(); a++) {
                        int amount = Math.min(conduit.space(), extractionAllowance());
                        if (amount <= 0) break;
                        Aspect aspect = types.get(Math.floorMod(a + cursor, types.size()));
                        if (!conduit.allows(dir, aspect, true) || !hasReceiver(aspect, color)) continue;
                        // ThE synchronously queries our suction type from its getEssentiaType/Amount methods.
                        conduit.request(dir, aspect);
                        try {
                            Aspect sourceType = source.getEssentiaType(face);
                            int reportedAmount = source.getEssentiaAmount(face);
                            int available = sourceType == aspect ? reportedAmount : 0;
                            if (source instanceof IAspectContainer) {
                                AspectList contents = ((IAspectContainer) source).getAspects();
                                if (contents != null) available = Math.max(available, contents.getAmount(aspect));
                            }
                            amount = Math.min(amount, available);
                            if (amount <= 0) continue;
                            int extracted = source.takeEssentia(aspect, amount, face);
                            if (extracted > 0) {
                                int accepted = conduit.store(aspect, extracted, color);
                                record(conduit, accepted);
                                deliver(conduit, aspect, color);
                            }
                        } finally {
                            conduit.request(dir, null);
                        }
                    }
                }
            }
        } finally {
            transferring = false;
        }
    }

    private boolean hasReceiver(Aspect aspect, DyeColor color) {
        for (MTEnderEssentiaConduit outlet : conduits) {
            for (ForgeDirection dir : outlet.getExternalConnections()) {
                if (!outlet.accepts(dir, false)) continue;
                if (receives(outlet, dir, outlet.neighbour(dir), aspect, color)) return true;
            }
        }
        return false;
    }

    private boolean receives(MTEnderEssentiaConduit outlet, ForgeDirection dir, IEssentiaTransport target,
        Aspect aspect, DyeColor color) {
        if (!outlet.allows(dir, aspect, false) || outlet.port(dir).outputColor != color) return false;
        ForgeDirection face = dir.getOpposite();
        if (target == null || !target.canInputFrom(face) || target.getSuctionAmount(face) <= 0) return false;
        if (outlet.inputEnabled(dir) && target.getSuctionAmount(face) < MTEnderEssentiaConduit.SUCTION) return false;
        Aspect requested = target.getSuctionType(face);
        if (requested != null && requested != aspect) return false;
        // TileTubeFilter exposes its filter via IAspectContainer and always rejects direct container insertion.
        // It still transports matching essentia through the inherited TileTube API.
        if (target instanceof TileTubeFilter tube) return tube.aspectFilter == null || tube.aspectFilter == aspect;
        return !(target instanceof IAspectContainer) || ((IAspectContainer) target).doesContainerAccept(aspect);
    }

    private void deliver(MTEnderEssentiaConduit source, Aspect aspect, DyeColor color) {
        int remaining = source.stored(aspect, color);
        if (remaining <= 0) return;
        for (int i = 0; i < conduits.size(); i++) {
            MTEnderEssentiaConduit outlet = conduits.get(Math.floorMod(i + cursor, conduits.size()));
            for (ForgeDirection dir : outlet.getExternalConnections()) {
                if (!outlet.accepts(dir, false)) continue;
                IEssentiaTransport target = outlet.neighbour(dir);
                if (!receives(outlet, dir, target, aspect, color)) continue;
                int accepted = Math
                    .max(0, Math.min(remaining, target.addEssentia(aspect, remaining, dir.getOpposite())));
                if (accepted > 0) {
                    source.remove(aspect, accepted, color);
                    remaining -= accepted;
                    if (remaining == 0) return;
                }
            }
        }
    }
}
