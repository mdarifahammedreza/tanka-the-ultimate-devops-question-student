package com.finlab.payment.store;

import com.finlab.payment.domain.Merchant;
import java.util.Optional;

public interface MerchantStore {
    void insert(Merchant merchant);

    Optional<Merchant> findById(String id);
}
