package com.mockdata.zipfit.rentdeal;

/** 실거래가·주소 조회 실패. 서비스는 받은 만큼만 보여 주고 partial로 알린다. */
public class RentDealException extends RuntimeException {

	public RentDealException(String message) {
		super(message);
	}

	public RentDealException(String message, Throwable cause) {
		super(message, cause);
	}
}
