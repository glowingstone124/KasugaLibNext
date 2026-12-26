package cn.kycraft.lattice.create.compat.drive;

import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import com.simibubi.create.content.trains.graph.TrackGraph;

import net.neoforged.fml.ModList;

import java.util.Optional;

/**
 * A transient acquisition cursor. Vehicle devices receive the sampled value, never a track graph.
 */
public record ReferenceRailContact(TrackGraph graph, TravellingPoint point) {
    static Optional<ReferenceRailContact> of(TrackGraph graph, TravellingPoint point) {
        return graph == null || point == null || point.edge == null
                ? Optional.empty()
                : Optional.of(new ReferenceRailContact(graph, point));
    }

    public static Optional<ReferenceRailContact> find(
            Train train,
            TrainDeviceLocation location,
            String backend,
            TrainInputEvents.MotionFrame frame,
            boolean forward) {
        if (train == null
                || !train.id.equals(location.trainId())
                || frame == null
                || !location.carriageId()
                        .equals(forward ? frame.forwardCarriageId() : frame.reverseCarriageId()))
            return Optional.empty();
        if ("SIMURAIL".equals(backend))
            return ModList.get().isLoaded("simurail")
                    ? ExternalTrainCarriers.referenceContact(location, forward)
                    : Optional.empty();
        if (train.carriages.isEmpty()) return Optional.empty();
        var end = forward ? train.carriages.getFirst() : train.carriages.getLast();
        if (!location.carriageId().equals(((CarriageIdentity) end).lattice$carriageId()))
            return Optional.empty();
        if ("LOCONAUTICS".equals(backend))
            return ModList.get().isLoaded("loconautics")
                    ? Loconautics.find(train, location, forward)
                    : Optional.empty();
        if (train.derailed || !("CREATE".equals(backend) || "LATTICE".equals(backend)))
            return Optional.empty();
        var bogey =
                forward || end.bogeys.getSecond() == null
                        ? end.bogeys.getFirst()
                        : end.bogeys.getSecond();
        return bogey == null
                ? Optional.empty()
                : of(train.graph, forward ? bogey.leading() : bogey.trailing());
    }

    private static final class Loconautics {
        static Optional<ReferenceRailContact> find(
                Train train, TrainDeviceLocation location, boolean forward) {
            var members =
                    com.lycoris.loconautics.trainphysics.state.CreateTrainShadow.membersOf(train);
            if (location.carriageIndex() >= members.size()) return Optional.empty();
            var member = members.get(location.carriageIndex());
            var cart =
                    com.lycoris.loconautics.trainphysics.state.SableTrainRegistry.all().stream()
                            .filter(c -> c.id().equals(member.cart()))
                            .findFirst()
                            .orElse(null);
            if (cart == null || cart.car() == null || cart.isDerailed() || cart.isGhost())
                return Optional.empty();
            boolean first =
                    (com.lycoris.loconautics.trainphysics.state.CreateTrainShadow.senseOf(
                                            cart, member.reversed())
                                    > 0)
                            == forward;
            var car = cart.car();
            var bogey =
                    car.bogeys().isEmpty()
                            ? null
                            : first ? car.bogeys().getFirst() : car.bogeys().getLast();
            if (bogey != null && cart.isBogeyOffTrack(bogey.localPos())) return Optional.empty();
            var rail = bogey == null ? car.carriage() : bogey.rail();
            return rail == null
                    ? Optional.empty()
                    : of(rail.graph(), first ? rail.leading() : rail.trailing());
        }
    }
}
