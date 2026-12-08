package com.finlab.payment.grpc;

import com.finlab.payment.domain.ErrorCode;
import com.finlab.payment.domain.Merchant;
import com.finlab.payment.domain.PaymentException;
import com.finlab.payment.service.MerchantService;
import com.finlab.payment.service.PaymentProcessor;
import com.finlab.payment.service.PaymentQueries;
import com.finlab.payment.service.PaymentRequest;
import com.finlab.proto.payment.v1.CreateMerchantRequest;
import com.finlab.proto.payment.v1.CreateMerchantResponse;
import com.finlab.proto.payment.v1.GetMerchantRequest;
import com.finlab.proto.payment.v1.GetMerchantResponse;
import com.finlab.proto.payment.v1.GetMerchantWebhookConfigRequest;
import com.finlab.proto.payment.v1.GetMerchantWebhookConfigResponse;
import com.finlab.proto.payment.v1.GetPaymentRequest;
import com.finlab.proto.payment.v1.GetPaymentResponse;
import com.finlab.proto.payment.v1.ListPaymentsRequest;
import com.finlab.proto.payment.v1.ListPaymentsResponse;
import com.finlab.proto.payment.v1.PayMerchantRequest;
import com.finlab.proto.payment.v1.PayMerchantResponse;
import com.finlab.proto.payment.v1.PaymentServiceGrpc;
import com.finlab.proto.payment.v1.RefundRequest;
import com.finlab.proto.payment.v1.RefundResponse;
import com.finlab.proto.payment.v1.TransferRequest;
import com.finlab.proto.payment.v1.TransferResponse;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Thin transport adapter: maps protos to service calls and domain errors to gRPC statuses. */
@Component
public class PaymentGrpcService extends PaymentServiceGrpc.PaymentServiceImplBase {
    private static final Logger log = LoggerFactory.getLogger(PaymentGrpcService.class);

    private final PaymentProcessor processor;
    private final PaymentQueries queries;
    private final MerchantService merchants;

    public PaymentGrpcService(PaymentProcessor processor, PaymentQueries queries, MerchantService merchants) {
        this.processor = processor;
        this.queries = queries;
        this.merchants = merchants;
    }

    @Override
    public void createMerchant(CreateMerchantRequest r, StreamObserver<CreateMerchantResponse> out) {
        respond(out, () -> {
            Merchant m = merchants.create(r.getOwnerUserId(), r.getName(), r.getWebhookUrl(), r.getCurrency());
            return CreateMerchantResponse.newBuilder().setMerchant(ProtoMapper.toProto(m))
                    .setWebhookSecret(m.webhookSecret()).build();
        });
    }

    @Override
    public void getMerchant(GetMerchantRequest r, StreamObserver<GetMerchantResponse> out) {
        respond(out, () -> GetMerchantResponse.newBuilder()
                .setMerchant(ProtoMapper.toProto(merchants.get(r.getMerchantId()))).build());
    }

    @Override
    public void transfer(TransferRequest r, StreamObserver<TransferResponse> out) {
        respond(out, () -> TransferResponse.newBuilder().setPayment(ProtoMapper.toProto(processor.transfer(
                new PaymentRequest(r.getIdempotencyKey(), r.getUserId(), r.getFromWalletId(), r.getToWalletId(),
                        "", r.getAmountMinor(), r.getCurrency(), r.getNote())))).build());
    }

    @Override
    public void payMerchant(PayMerchantRequest r, StreamObserver<PayMerchantResponse> out) {
        respond(out, () -> PayMerchantResponse.newBuilder().setPayment(ProtoMapper.toProto(processor.payMerchant(
                new PaymentRequest(r.getIdempotencyKey(), r.getUserId(), r.getFromWalletId(), "",
                        r.getMerchantId(), r.getAmountMinor(), r.getCurrency(), r.getNote())))).build());
    }

    @Override
    public void refund(RefundRequest r, StreamObserver<RefundResponse> out) {
        respond(out, () -> RefundResponse.newBuilder().setPayment(ProtoMapper.toProto(
                processor.refund(r.getIdempotencyKey(), r.getUserId(), r.getPaymentId()))).build());
    }

    @Override
    public void getPayment(GetPaymentRequest r, StreamObserver<GetPaymentResponse> out) {
        respond(out, () -> GetPaymentResponse.newBuilder().setPayment(ProtoMapper.toProto(
                queries.get(r.getPaymentId(), r.getUserId()))).build());
    }

    @Override
    public void listPayments(ListPaymentsRequest r, StreamObserver<ListPaymentsResponse> out) {
        respond(out, () -> {
            ListPaymentsResponse.Builder b = ListPaymentsResponse.newBuilder();
            queries.list(r.getUserId(), r.getLimit()).forEach(p -> b.addPayments(ProtoMapper.toProto(p)));
            return b.build();
        });
    }

    @Override
    public void getMerchantWebhookConfig(GetMerchantWebhookConfigRequest r,
                                         StreamObserver<GetMerchantWebhookConfigResponse> out) {
        respond(out, () -> {
            Merchant m = merchants.get(r.getMerchantId());
            return GetMerchantWebhookConfigResponse.newBuilder().setWebhookUrl(m.webhookUrl())
                    .setWebhookSecret(m.webhookSecret()).build();
        });
    }

    private <T> void respond(StreamObserver<T> out, Supplier<T> work) {
        try {
            out.onNext(work.get());
            out.onCompleted();
        } catch (PaymentException e) {
            if (e.code() == ErrorCode.INVALID_ARGUMENT) {
                log.warn("rejected invalid request reason={}", e.getMessage());
            }
            out.onError(toStatus(e.code()).withDescription(e.getMessage()).asRuntimeException());
        } catch (RuntimeException e) {
            log.error("unhandled error", e);
            out.onError(Status.INTERNAL.withDescription("internal error").asRuntimeException());
        }
    }

    private static Status toStatus(ErrorCode code) {
        return switch (code) {
            case INVALID_ARGUMENT -> Status.INVALID_ARGUMENT;
            case NOT_FOUND -> Status.NOT_FOUND;
            case PERMISSION_DENIED -> Status.PERMISSION_DENIED;
            case FAILED_PRECONDITION -> Status.FAILED_PRECONDITION;
            case INTERNAL -> Status.INTERNAL;
        };
    }
}
