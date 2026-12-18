package io.github.rickybrent.minimal_symlayer_keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmsOtpTest {
	@Test
	fun findsKoreanVerificationCodes() {
		assertEquals("123456", SmsOtp.extract("[Web발신]\n[카카오] 인증번호 [123456]을 입력해주세요."))
		assertEquals("482913", SmsOtp.extract("[토스] 인증번호: 482913 타인에게 절대 알려주지 마세요."))
		assertEquals("0512", SmsOtp.extract("[Web발신] 본인확인 인증번호(0512)입력시 정상처리 됩니다."))
		assertEquals("774120", SmsOtp.extract("[네이버] 보안코드 774120 를 입력하세요. 3분 내 유효"))
	}

	@Test
	fun findsEnglishCodes() {
		assertEquals("123456", SmsOtp.extract("G-123456 is your Google verification code."))
		assertEquals("8812", SmsOtp.extract("Your code is 8812"))
	}

	@Test
	fun skipsNumbersThatAreNotCodes() {
		// Phone numbers, amounts and dates next to the code are not picked.
		assertEquals("135790", SmsOtp.extract("[국민카드] 인증번호 135790 문의 1588-1688"))
		assertEquals("246810", SmsOtp.extract("결제금액 15,000원 승인번호 246810"))
		assertEquals("932100", SmsOtp.extract("2026년 12월 19일 인증번호 932100"))
	}

	@Test
	fun ignoresMessagesWithoutAKeyword() {
		assertNull(SmsOtp.extract("내일 1430에 만나요"))
		assertNull(SmsOtp.extract("[쿠팡] 주문하신 상품이 발송되었습니다. 운송장 5839201"))
		assertNull(SmsOtp.extract("인증이 완료되었습니다."))
	}
}
