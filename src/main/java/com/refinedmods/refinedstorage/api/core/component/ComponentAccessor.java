package com.refinedmods.refinedstorage.api.core.component;

public interface ComponentAccessor<C> {

    <I extends C> I getComponent(Class<I> componentType);
}
