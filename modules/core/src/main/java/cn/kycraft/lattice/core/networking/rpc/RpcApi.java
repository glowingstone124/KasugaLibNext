package cn.kycraft.lattice.core.networking.rpc;

import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.minecraft.payload.PayloadReg;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.Lazy;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.apache.commons.lang3.NotImplementedException;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
/**
 * Defines the receiving sides, codec and registration for one named NeoForge RPC.
 * Configure the endpoint before payload registration. The supplied player selects the
 * outgoing route: a {@link ServerPlayer} targets that player's client; other values,
 * including {@code null}, target the server.
 *
 * @param <T> request packet type sent by the transport
 * @param <S> concrete endpoint type returned by configuration methods
 */
public abstract class RpcApi<T extends CustomPacketPayload, S extends RpcApi<T, S>> {
    PayloadReg<T> requestRegistration;
    private boolean mainThread = false;
    private boolean executableOnServer;
    private boolean executableOnClient;

    /**
     * Prepares the request registration at {@code rpc/<name>/request}. The codec is
     * resolved when the payload is registered, so subclasses can initialize it after construction.
     *
     * @param name path segment or path identifying this RPC in the parent namespace
     */
    public RpcApi(String name) {
        requestRegistration = new PayloadReg<>("rpc/" + name + "/request", this::getRequestCodec);
    }

    /**
     * Returns this endpoint as its concrete fluent type.
     *
     * @return this endpoint
     */
    @SuppressWarnings("unchecked")
    protected S self() {
        return (S) this;
    }

    /**
     * Supplies the wire codec for the entire request packet, including any envelope.
     *
     * @return codec used by the request payload registration
     */
    protected abstract StreamCodec<FriendlyByteBuf, T> getRequestCodec();

    /**
     * Sends the request from the client to the server.
     *
     * @param request packet to send
     * @throws IllegalStateException if server execution has not been enabled
     */
    public void call(T request) {
        this.call(request, null);
    }

    /**
     * Sends the request to one player on the server-to-client route, or to the server
     * on the client-to-server route.
     *
     * @param request packet to send
     * @param player server player whose client should receive the request; {@code null}
     *         or another player routes to the server
     * @throws IllegalStateException if the destination side has not been enabled
     */
    public void call(T request, Player player) {
        if(player instanceof ServerPlayer serverPlayer) {
            if(!executableOnClient) {
                throw new IllegalStateException("This RPC is not executable on client!");
            }
            PacketDistributor.sendToPlayer(serverPlayer, request);
        } else {
            if(!executableOnServer) {
                throw new IllegalStateException("This RPC is not executable on server!");
            }
            PacketDistributor.sendToServer(request);
        }
    }

    /**
     * Dispatches a received request to {@link #handle}. By default the hook runs in
     * the incoming payload handler; {@link #runOnMainThread()} submits it through
     * {@link IPayloadContext#enqueueWork(Runnable)} instead.
     *
     * @param request decoded request
     * @param context context supplied for this delivery
     */
    protected void handleInternal(T request, IPayloadContext context) {
        if(this.mainThread) {
            context.enqueueWork(() -> handle(request, context));
        } else {
            handle(request, context);
        }
    }

    /**
     * Receives a request on an enabled side. Override this hook to process the
     * packet; the base implementation leaves it unhandled.
     *
     * @param request decoded request
     * @param context context of the incoming payload
     */
    public void handle(T request, IPayloadContext context) {}


    /**
     * Installs the server-side request handler and enables sending requests to the server.
     *
     * @return this endpoint for further configuration
     */
    public S executeOnServer() {
        requestRegistration.server(() -> this::handleInternal);
        this.executableOnServer = true;
        return self();
    }

    /**
     * Installs the client-side request handler and enables sending requests to a server player's client.
     *
     * @return this endpoint for further configuration
     */
    public S executeOnClient() {
        requestRegistration.client(() -> this::handleInternal);
        this.executableOnClient = true;
        return self();
    }

    /**
     * Routes incoming request processing through the payload context's main-thread
     * work queue. The context may execute the work immediately if already on that
     * thread. This setting controls the request hook rather than the caller's future callbacks.
     *
     * @return this endpoint for further configuration
     */
    public S runOnMainThread() {
        this.mainThread = true;
        return self();
    }

    /**
     * Attaches the request payload to the registration tree. Use a parent that
     * supplies the mod namespace before the payload-registration stage.
     *
     * @param parent registration node that owns the request payload
     * @return this endpoint
     */
    public S register(Reg<?, ?> parent) {
        requestRegistration.setParent(parent);
        return self();
    }

    /**
     * Request/reply endpoint with three payloads: request, response and error.
     * Each starts with a VarLong session ID followed by its value codec. Responses
     * carry an {@code R}; errors carry the remote exception's message. A matching
     * reply or a timeout sweep retires a local session.
     *
     * @param <T> request body type
     * @param <R> successful response body type
     * @param <S> concrete request/reply endpoint type
     */
    public static abstract class WithResponse<T, R, S extends WithResponse<T,R,S>> extends RpcApi<IdentifiedRpcPacketType<T>.Packet, S> {
        /**
         * Text body of a remote failure. The enclosing error packet carries its session ID separately.
         */
        public static class Error {

            /**
             * Stores the message to send to the caller.
             *
             * @param content error text; supply a non-null string for wire encoding
             */
            public Error(String content) {
                this.content = content;
            }

            String content;

            /**
             * Returns the remote message used to construct the caller's exception.
             *
             * @return stored message text
             */
            public String getContent() {
                return content;
            }

            /**
             * Encodes and decodes the message with {@link ByteBufCodecs#STRING_UTF8}.
             */
            public static StreamCodec<FriendlyByteBuf, Error> CODEC = StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8,
                    Error::getContent,
                    Error::new
            );
        }

        private Duration timeout = Duration.ofSeconds(30);

        IdentifiedRpcPacketType<T> requestSerializer;
        IdentifiedRpcPacketType<R> responseSerializer;
        IdentifiedRpcPacketType<Error> errorSerializer;

        /**
         * Owns this endpoint's outstanding caller-side sessions, their expected players,
         * and their deadlines. Replies and timeout sweeps complete futures outside the manager lock.
         */
        protected RpcSessionManager<R> sessionManager = new RpcSessionManager<>();
        PayloadReg<IdentifiedRpcPacketType<R>.Packet> responseRegistration;
        PayloadReg<IdentifiedRpcPacketType<Error>.Packet> errorRegistration;
        /**
         * Prepares the {@code request}, {@code response} and {@code error} registrations
         * under {@code rpc/<name>/}. The per-payload type and value codec are resolved lazily.
         *
         * @param name endpoint path in the parent namespace
         */
        public WithResponse(String name) {
            super(name);

            requestSerializer = new IdentifiedRpcPacketType<>(()->requestRegistration.getEntry(), this::getRequestPayloadCodec);
            responseSerializer = new IdentifiedRpcPacketType<>(()->responseRegistration.getEntry(), this::getResponsePayloadCodec);
            errorSerializer = new IdentifiedRpcPacketType<>(()->errorRegistration.getEntry(), ()->Error.CODEC);

            responseRegistration = new PayloadReg<>("rpc/" + name + "/response", responseSerializer::getCodec);
            errorRegistration = new PayloadReg<>("rpc/" + name + "/error", errorSerializer::getCodec);
        }

        /**
         * Sets the timeout for subsequent calls. The session records its deadline when
         * assigned, in milliseconds; call {@link #tick()} periodically to process it.
         *
         * @param timeout new duration, or {@code null} to restore 30 seconds
         * @return this endpoint
         */
        public S setTimeout(Duration timeout) {
            this.timeout = timeout != null ? timeout : Duration.ofSeconds(30);
            return self();
        }

        /**
         * Sets the timeout for new sessions in seconds.
         *
         * @param seconds timeout duration; zero or a negative value makes new sessions eligible
         *         for expiry at the next deadline sweep
         * @return this endpoint
         */
        public S setTimeoutSeconds(long seconds) {
            return setTimeout(Duration.ofSeconds(seconds));
        }

        /**
         * Sets the timeout for new sessions in milliseconds.
         *
         * @param millis timeout duration; zero or a negative value makes new sessions eligible
         *         for expiry at the next deadline sweep
         * @return this endpoint
         */
        public S setTimeoutMillis(long millis) {
            return setTimeout(Duration.ofMillis(millis));
        }

        /**
         * Sets the timeout for new sessions in milliseconds.
         *
         * @param timeout duration in milliseconds
         * @return this endpoint
         * @deprecated use {@link #setTimeoutMillis(long)} or {@link #setTimeoutSeconds(long)}
         *             to make the unit explicit
         */
        @Deprecated
        public S setTimeout(long timeout) {
            return setTimeoutMillis(timeout);
        }

        /**
         * Supplies the codec for the request body. The envelope writes the VarLong session ID first.
         *
         * @return codec for values passed to {@code run}
         */
        protected abstract StreamCodec<? super FriendlyByteBuf, T> getRequestPayloadCodec();
        /**
         * Supplies the codec for a successful response body. Error replies use {@link Error#CODEC}.
         *
         * @return codec for values produced by the handler
         */
        protected abstract StreamCodec<? super FriendlyByteBuf, R> getResponsePayloadCodec();


        /**
         * Returns the composite codec for the ID and the request body.
         *
         * @return lazily cached request-envelope codec
         */
        @Override
        protected StreamCodec<FriendlyByteBuf, IdentifiedRpcPacketType<T>.Packet> getRequestCodec() {
            return requestSerializer.getCodec();
        }

        /**
         * Starts a client-to-server call and returns the local result future. Periodic
         * {@link #tick()} calls drive expiry of requests that receive no reply.
         *
         * @param request value to encode after the session ID
         * @return future for the server's result
         * @throws IllegalStateException if server execution has not been enabled
         * @throws ArithmeticException if the configured duration does not fit in milliseconds
         */
        public CompletableFuture<R> run(T request) {
            return run(request, null);
        }

        /**
         * Allocates a local session, sends its ID with the request, and returns its future.
         * A non-null player is recorded as the expected reply source and matched using
         * {@code equals}; a null player leaves the session unbound. A matching success
         * completes the future with a value; an error reply completes it with a local
         * {@link RuntimeException} containing the remote message. {@link #tick()} completes
         * expired sessions with {@link RpcTimeoutException}.
         *
         * <p>Cancelling the returned future cancels the local wait. The remote invocation
         * continues independently, and the manager retires the entry on a matching reply
         * or expiry. A synchronous send failure propagates to the caller after allocation;
         * the outstanding entry remains eligible for the same cleanup.</p>
         *
         * @param request value to encode after the session ID
         * @param player server player for a client-bound request, or {@code null} to call the server;
         *         another player also routes to the server and is retained for reply matching
         * @return future associated with the allocated session
         * @throws IllegalStateException if the selected destination has not been enabled
         * @throws ArithmeticException if the configured duration does not fit in milliseconds
         */
        public CompletableFuture<R> run(T request, Player player) {
            RpcSessionManager.Session<R> session = sessionManager.assign(timeout.toMillis(), player);
            super.call(session.wrap(requestSerializer, request), player);
            return session.future();
        }

        /**
         * Settles a matching outstanding session with the decoded result. A late,
         * duplicate, or wrong-player reply leaves other sessions unchanged.
         *
         * @param id session ID from the reply
         * @param value decoded result
         * @param player reply source compared with the session's expected player
         */
        public void receive(Long id, R value, Player player) {
            sessionManager.accept(id, value, player);
        }

        /**
         * Settles a matching outstanding session exceptionally, reconstructing a local
         * {@link RuntimeException} from the remote message rather than its exception type.
         *
         * @param id session ID from the error reply
         * @param value decoded remote error
         * @param player reply source compared with the session's expected player
         */
        public void error(Long id, Error value, Player player) {
            sessionManager.reject(id, new RuntimeException(value.getContent()), player);
        }

        /**
         * Expires all sessions whose deadlines are at or before the sweep's current time.
         * Call regularly on the side that sends requests, for example from a client tick.
         * Futures are completed on the thread performing this sweep, outside the manager lock.
         */
        public void tick() {
            sessionManager.checkTimeout();
        }

        /**
         * Unpacks a successful response and passes the context's player into session matching.
         *
         * @param response decoded, ID-prefixed success packet
         * @param context payload context supplying the reply source
         * @throws UnsupportedOperationException if queried during configuration, when the
         *         payload context does not provide a player
         */
        public void handleResponse(IdentifiedRpcPacketType<R>.Packet response, IPayloadContext context) {
            receive(response.getId(), response.getValue(), context.player());
        }
        /**
         * Unpacks an error reply and passes the context's player into session matching.
         *
         * @param response decoded, ID-prefixed error packet
         * @param context payload context supplying the reply source
         * @throws UnsupportedOperationException if queried during configuration, when the
         *         payload context does not provide a player
         */
        public void handleError(IdentifiedRpcPacketType<Error>.Packet response, IPayloadContext context) {
            error(response.getId(), response.getValue(), context.player());
        }

        /**
         * Processes a request body. The default calls {@link #handleInstant} on the
         * current handler thread and turns its result or thrown {@link Exception} into
         * an already-completed future. Override this method to return asynchronous work.
         *
         * @param request decoded request body
         * @param context context of the request on its receiving side
         * @return non-null future whose completion supplies the reply value or failure
         */
        public CompletableFuture<R> handle(T request, IPayloadContext context) {
            try {
                return CompletableFuture.completedFuture(handleInstant(request, context));
            }catch (Exception e) {
                return CompletableFuture.failedFuture(e);
            }
        }

        /**
         * Hook for synchronous request/reply implementations. Override this hook or
         * provide an asynchronous body handler in {@link #handle(Object, IPayloadContext)}.
         *
         * @param request decoded request body
         * @param context context of the request on its receiving side
         * @return response value accepted by the response payload codec
         * @throws NotImplementedException when the base hook is called
         */
        public R handleInstant(T request, IPayloadContext context) {
            throw new NotImplementedException();
        }

        /**
         * Invokes the body handler and preserves the request's ID in the reply. On
         * success or failure, completion submits the actual send through the payload
         * context's main-thread work queue. The error body carries the failure's message;
         * supply a non-null message when completing a handler exceptionally.
         *
         * @param request decoded request envelope
         * @param context context used to schedule and send the reply
         */
        @Override
        public void handle(IdentifiedRpcPacketType<T>.Packet request, IPayloadContext context) {
            CompletableFuture<R> future = handle(request.getValue(), context);
            future.whenComplete((result, exception) -> {
                // Both the success and the error reply hop to the main thread — replying from the
                // network thread would race the client's session bookkeeping.
                context.enqueueWork(() -> {
                    if (exception != null) {
                        context.reply(errorSerializer.wrap(request.getId(), new Error(exception.getMessage())));
                        return;
                    }
                    context.reply(responseSerializer.wrap(request.getId(), result));
                });
            });
        }

        /**
         * Enables requests received by the server and installs matching response and
         * error handlers on the client.
         *
         * @return this endpoint
         */
        @Override
        public S executeOnServer() {
            super.executeOnServer();
            responseRegistration.client(() -> this::handleResponse);
            errorRegistration.client(() -> this::handleError);
            return self();
        }

        /**
         * Enables requests received by a client and installs matching response and
         * error handlers on the server.
         *
         * @return this endpoint
         */
        @Override
        public S executeOnClient() {
            super.executeOnClient();
            responseRegistration.server(() -> this::handleResponse);
            errorRegistration.server(() -> this::handleError);
            return self();
        }

        /**
         * Attaches the request, response and error payloads to the same registration parent.
         *
         * @param parent registration node that supplies the namespace for all three payloads
         * @return this endpoint
         */
        @Override
        public S register(Reg<?, ?> parent) {
            super.register(parent);
            responseRegistration.setParent(parent);
            errorRegistration.setParent(parent);
            return self();
        }
    }

    /**
     * One-way endpoint: a single request payload carries the body directly, without
     * a session ID or response channel.
     *
     * @param <T> request body type
     * @param <S> concrete one-way endpoint type
     */
    public static abstract class WithOutResponse<T, S extends WithOutResponse<T, S>> extends RpcApi<RpcApi.WithOutResponse<T, S>.Wrapper, S> {
        /**
         * Prepares the one-way request registration under {@code rpc/<name>/request}.
         *
         * @param name endpoint path in the parent namespace
         */
        public WithOutResponse(String name) {
            super(name);
        }


        /**
         * Lazily wraps the subclass's body codec to construct or unwrap this endpoint's
         * {@link Wrapper}; the wire representation is just the encoded body.
         */
        protected Lazy<StreamCodec<FriendlyByteBuf, Wrapper>> requestCodec = Lazy.of(()->StreamCodec.composite(getRequestPayloadCodec(), Wrapper::getValue, Wrapper::new));


        /**
         * Returns the cached request codec for the one-way wrapper.
         *
         * @return codec for the registered request payload
         */
        @Override
        protected StreamCodec<FriendlyByteBuf, Wrapper> getRequestCodec() {
            return requestCodec.get();
        }


        /**
         * Supplies the codec for the one-way request body.
         *
         * @return codec for the value exposed by {@link Wrapper#getValue()}
         */
        protected abstract StreamCodec<FriendlyByteBuf, T> getRequestPayloadCodec();

        /**
         * Associates a body with this one-way endpoint's registered payload type.
         */
        public class Wrapper implements CustomPacketPayload {
            T value;

            /**
             * Wraps the supplied body directly for transport.
             *
             * @param value request body to retain
             */
            public Wrapper(T value) {
                this.value = value;
            }

            /**
             * Returns the body carried by this wrapper.
             *
             * @return the wrapped request value
             */
            public T getValue() {
                return value;
            }

            /**
             * Looks up the Minecraft payload type of the enclosing one-way endpoint.
             *
             * @return request type populated during payload registration
             */
            @Override
            public Type<? extends CustomPacketPayload> type() {
                return requestRegistration.getEntry();
            }
        }


        /**
         * Processes a one-way body on the receiving side. Override this hook to act on
         * the request; producing a reply is not part of this dispatch.
         *
         * @param request decoded request body
         * @param context context of the incoming payload
         * @throws NotImplementedException when the base hook is called
         */
        public void handleInstant(T request, IPayloadContext context) {
            throw new NotImplementedException();
        }

        /**
         * Unwraps the received one-way payload and dispatches it to {@link #handleInstant}.
         *
         * @param request one-way payload
         * @param context context supplied to the body handler
         */
        @Override
        public void handle(Wrapper request, IPayloadContext context) {
            handleInstant(request.value, context);
        }

        /**
         * Wraps a request body and sends it along the route selected by the player.
         *
         * @param request body for the request codec
         * @param p server player whose client should receive the request; {@code null}
         *         or another player routes to the server
         * @throws IllegalStateException if the destination side has not been enabled
         */
        public void call(T request, Player p) {
            super.call(new Wrapper(request), p);
        }
        /**
         * Wraps a request body and sends it to the server without creating a response session.
         *
         * @param request body for the request codec
         * @throws IllegalStateException if server execution has not been enabled
         */
        public void call(T request) {
            this.call(request, null);
        }
    }
}
