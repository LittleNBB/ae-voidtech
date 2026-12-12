package dev.voidcore.client;

import static dev.voidcore.client.VoidArmorShell.Finish.*;

final class VoidArmorHelmet {
    static VoidArmorShell create() {
        VoidArmorShell helm = new VoidArmorShell(1, -4);
        helm.box(INK, -4.56F, -8.56F, -4.56F, 4.56F, .56F, 4.56F);
        helm.box(SLATE, -4.24F, -8.88F, -4.87F, 4.24F, -7.6F, 4.61F);
        helm.box(RAIL, -.92F, -9.14F, -4.72F, .92F, -8.72F, 4.72F);
        helm.front(DEPTH, INK, 4.94F, .5F, -4, -7, 4, -7, 4, -1, -4, -1);
        helm.box(INK, -3.62F, -1.27F, -5.14F, 3.62F, .47F, -4.38F);
        helm.box(SLATE, -1.54F, -1.46F, -5.42F, 1.54F, .53F, -4.94F);
        helm.box(INK, -.62F, -.48F, -5.54F, .62F, .56F, -5.22F);
        helm.box(GOLD, -.5F, -8.75F, -5.22F, .5F, -6.79F, -4.64F);
        helm.box(LIGHT, -.46F, -5.99F, -5.04F, .46F, -4.03F, -4.87F);
        helm.back(RIB, INK, 4.82F, .62F, -4, -8.25F, 4, -8.25F, 4, -.42F, -4, -.42F);
        helm.box(RAIL, -1.04F, -8.78F, 4.46F, 1.04F, -.55F, 5.1F);
        helm.box(LIGHT, -.46F, -4.48F, 4.94F, .46F, -3.54F, 5.26F);
        helm.beginPairs();
        helm.box(IVORY, 1.18F, -9.26F, -4.79F, 4.22F, -8.34F, 2.69F);
        helm.front(MIST, SILVER, 5.25F, .83F, .62F, -8.64F, 4.5F, -8.64F, 4.5F, -6.6F, .62F, -6.6F);
        helm.box(IVORY, .69F, -7.52F, -5.5F, 2.54F, -6.13F, -5.04F);
        helm.box(GOLD, 2.52F, -6.53F, -5.15F, 4.31F, -5.84F, -4.77F);
        helm.box(SLATE, 3.78F, -6.82F, -5.24F, 4.88F, .04F, -3.92F);
        helm.front(CERAMIC, SILVER, 5.42F, .74F, 2.88F, -3.85F, 4.91F, -3.85F, 4.91F, -.98F, 2.88F, -.98F);
        helm.box(IVORY, 1.86F, -2.83F, -5.36F, 2.94F, -.43F, -4.64F);
        helm.box(VENT, 3.74F, -3.6F, -5.54F, 4.74F, -1.73F, -5.2F);
        helm.box(SLATE, 4.25F, -7.72F, -4.43F, 4.84F, -.54F, 4.33F);
        helm.side(MIST, SILVER, 5.03F, .66F, -4.72F, -8.47F, 3.91F, -8.47F, 3.91F, -6.38F, -4.72F, -6.38F);
        helm.side(IVORY, SLATE, 5.08F, .47F, -4.77F, -3.81F, -.62F, -3.81F, -.62F, -1.91F, -1.58F, -.95F, -4.77F, -.95F);
        helm.box(VENT, 4.66F, -6.09F, 1.43F, 5.09F, -1.12F, 4.39F);
        helm.box(INK, 4.72F, -6.55F, -2.33F, 5.31F, -2.34F, 1.8F);
        helm.side(SOCKET, SILVER, 5.55F, .57F, -2.16F, -4.47F, -.22F, -6.4F, 1.67F, -4.47F, -.22F, -2.51F);
        helm.box(GOLD, 5.34F, -4.98F, -.73F, 5.73F, -3.98F, .28F);
        helm.box(INLAY, 1.13F, -8.57F, 4.37F, 4.57F, -4.51F, 5.03F);
        helm.box(IVORY, 2.97F, -4.68F, 4.67F, 4.66F, -3.51F, 5.16F);
        helm.back(MIST, SILVER, 5.1F, .63F, 1.22F, -3.26F, 4.51F, -3.26F, 4.51F, -1.21F, 1.22F, -1.21F);
        return helm;
    }
}
