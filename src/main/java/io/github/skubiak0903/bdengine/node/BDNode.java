package io.github.skubiak0903.bdengine.node;

import java.util.List;

import com.google.gson.JsonObject;

public abstract class BDNode {
    public List<Double> transforms; // 4x4 Matrix (16 values)
    public transient JsonObject sourceData;
	
}