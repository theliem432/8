package com.easyplace;

import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;

public class EasyPlaceAddon extends MeteorAddon {
    public static final Category CATEGORY = new Category("Easy Place");

    @Override
    public void onInitialize() {
        Modules.get().add(new EasyPlace());
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(CATEGORY);
    }

    @Override
    public String getPackage() {
        return "com.easyplace";
    }
}
