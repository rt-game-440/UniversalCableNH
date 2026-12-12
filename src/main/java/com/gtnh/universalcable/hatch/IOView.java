package com.gtnh.universalcable.hatch;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** A controller sees native hatches. Only their host owns the world tile and AE node. */
public interface IOView {
    interface FluidPage {}
    interface Binding {
        void uc$bind(IGregTechTileEntity tile);
    }

    UniversalHatch host();

    default byte ioColor() {
        return host().getColor();
    }
}
