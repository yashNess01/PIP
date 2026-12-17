package com.company.catalogsync.service;

import com.company.catalogsync.dto.request.ProductFilter;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.PriceChangeView;
import com.company.catalogsync.dto.response.ProductView;
import com.company.catalogsync.model.AccessScope;

/** See {@link ProductQueryServiceImpl} for the implementation. */
public interface ProductQueryService {

    PageResult<ProductView> search(ProductFilter f, Integer page, Integer size, String sort, AccessScope scope);

    ProductView get(String publicId, AccessScope scope);

    PageResult<PriceChangeView> priceHistory(String publicId, Integer page, Integer size, AccessScope scope);
}
