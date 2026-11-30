package pro.minehouse.spaceclient;

/** A living entity's render state carrying how its ship turns it ({@link ShipClient#riderTilt}). */
public interface ShipTilted {
	org.joml.Quaternionf minehouseSpace$tilt();

	void minehouseSpace$setTilt(org.joml.Quaternionf tilt);
}
