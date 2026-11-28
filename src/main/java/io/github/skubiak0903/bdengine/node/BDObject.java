package io.github.skubiak0903.bdengine.node;

import com.google.gson.JsonElement;

public class BDObject extends BDNode {
	public boolean isItemDisplay;
	public boolean isBlockDisplay;
	public boolean isTextDisplay;
	public boolean isSprite;
	public boolean isInteraction;
	public boolean isHitbox;
	public boolean isParticle;
	public boolean isMarker;
	public String name;
	public String objectName;
    public Brightness brightness;
    public int emissiveIntensity;
    public String nbt;
    public TagHead tagHead;
    //public List<?> textureValueList;
    //public ? paintTexture;
    public JsonElement defaultTextureValue;
    
    public static class TagHead {
        public String Value; // Base64 head texture
    }
    
    public static class Brightness {
        public int sky;
        public int block;
    } 
}
