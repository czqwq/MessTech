package com.MessTech.common.machine.AIC.assembly;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import appeng.api.storage.data.IAEStack;

/** One paid period per source, fluid and interval across all advancing lanes. */
public final class AssemblyUpkeep {

    private record Key(String source, IAEStack<?> fluid, int period) {}

    private record Rate(long amount, int reserve) {}

    private record Credit(long amount, int remaining) {}

    private final Map<Key, Credit> credits = new LinkedHashMap<>();

    public static final class Demand {

        private final Map<Key, Rate> rates = new LinkedHashMap<>();

        void add(String source, IAEStack<?> fluid, int period, long amount, int reserve) {
            if (fluid == null || amount <= 0 || period != 20 && period != 100)
                throw new IllegalArgumentException("upkeep");
            rates.merge(
                new Key(
                    source,
                    fluid.copy()
                        .setStackSize(1),
                    period),
                new Rate(amount, reserve),
                (a, b) -> new Rate(Math.max(a.amount, b.amount), Math.max(a.reserve, b.reserve)));
        }

        public String describe() {
            StringBuilder text = new StringBuilder();
            rates.forEach((key, rate) -> {
                AssemblyResources fluid = new AssemblyResources();
                fluid.add(key.fluid, rate.amount);
                text.append("\n")
                    .append(
                        net.minecraft.util.StatCollector.translateToLocalFormatted(
                            "aic.assembly.gui.upkeep",
                            fluid.describe(),
                            key.period,
                            rate.reserve));
            });
            return text.toString();
        }

        public NBTTagList write() {
            NBTTagList list = new NBTTagList();
            rates.forEach((key, rate) -> list.appendTag(save(key, rate.amount, rate.reserve)));
            return list;
        }

        public static Demand read(NBTTagList list) {
            Demand result = new Demand();
            for (int i = 0; i < list.tagCount(); i++) {
                var tag = list.getCompoundTagAt(i);
                var fluid = AssemblyResources.read(tag.getTagList("fluid", 10))
                    .firstStack();
                result.add(
                    tag.getString("source"),
                    fluid,
                    tag.getInteger("period"),
                    fluid.getStackSize(),
                    tag.getInteger("ticks"));
            }
            return result;
        }
    }

    private static NBTTagCompound save(Key key, long amount, int ticks) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("source", key.source);
        tag.setInteger("period", key.period);
        tag.setInteger("ticks", ticks);
        AssemblyResources fluid = new AssemblyResources();
        fluid.add(key.fluid, amount);
        tag.setTag("fluid", fluid.write());
        return tag;
    }

    private static Demand merge(List<Demand> active) {
        Demand result = new Demand();
        for (var demand : active) demand.rates
            .forEach((key, rate) -> result.add(key.source, key.fluid, key.period, rate.amount, rate.reserve));
        return result;
    }

    private boolean prepaid(Key key, long amount) {
        Credit paid = credits.get(key);
        return paid != null && paid.remaining > 0 && paid.amount == amount;
    }

    public AssemblyResources reserve(List<Demand> active, Demand starting) {
        Map<Key, Long> needs = new LinkedHashMap<>();
        merge(active).rates.forEach((key, rate) -> { if (!prepaid(key, rate.amount)) needs.put(key, rate.amount); });
        starting.rates
            .forEach((key, rate) -> needs.merge(key, Math.multiplyExact(rate.amount, rate.reserve), Math::max));
        AssemblyResources result = new AssemblyResources();
        needs.forEach((key, amount) -> result.add(key.fluid, amount));
        return result;
    }

    public boolean advance(List<Demand> active, Predicate<AssemblyResources> payment) {
        Demand merged = merge(active);
        AssemblyResources due = new AssemblyResources();
        merged.rates.forEach((key, rate) -> { if (!prepaid(key, rate.amount)) due.add(key.fluid, rate.amount); });
        if (!due.isEmpty() && !payment.test(due)) return false;
        merged.rates.forEach((key, rate) -> {
            int left = prepaid(key, rate.amount) ? credits.get(key).remaining : key.period;
            if (left == 1) credits.remove(key);
            else credits.put(key, new Credit(rate.amount, left - 1));
        });
        return true;
    }

    public NBTTagList write() {
        NBTTagList list = new NBTTagList();
        credits.forEach((key, credit) -> list.appendTag(save(key, credit.amount, credit.remaining)));
        return list;
    }

    public void load(NBTTagList list) {
        credits.clear();
        Demand.read(list).rates.forEach((key, rate) -> credits.put(key, new Credit(rate.amount, rate.reserve)));
    }
}
