package cn.kycraft.lattice.create.content.train.graph;

import java.util.WeakHashMap;

public class TrainDistanceIntegrator {
    protected double distance = 0.0F;
    protected WeakHashMap<Object, Double> objectDistances = new WeakHashMap<>();

    public TrainDistanceIntegrator() {}

    public void addDistance(double deltaDistance){
        this.distance += deltaDistance;
    }

    public boolean isNewDistance(Object object){
        return objectDistances.containsKey(object);
    }

    public double getDistance(Object object){
        return objectDistances.containsKey(object) ?
                distance - objectDistances.get(object)
                : 0.0F;
    }

    /**
     * Return the signed distance accumulated since this observer's last read and
     * advance only its baseline. The first read after creation or reset returns zero.
     */
    public double getAndResetDistance(Object object) {
        Double previous = objectDistances.put(object, distance);
        return previous == null ? 0.0 : distance - previous;
    }

    public void resetDistance(Object object){
        objectDistances.remove(object);
    }

    public void resetDistance(){
        objectDistances.clear();
        distance = 0.0F;
    }
}
