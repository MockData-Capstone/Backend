package com.mockdata.zipfit.listinglink;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.support.ScenarioTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** LINK-01 */
class ListingLinkIntegrationTest extends ScenarioTestSupport {

	@Test
	@DisplayName("후보지 위치와 확정 조건으로 사이트별 링크를 만들고, 반영하지 못한 조건을 알려준다")
	void createLinks() throws Exception {
		Scenario s = analyzedWorkspace();
		Long candidateId = addCandidates(s, 1).getFirst();
		String path = "/api/workspaces/%d/listing-links".formatted(s.workspaceId());

		mockMvc.perform(bearer(get(path).param("candidateId", candidateId.toString()), s.guest()))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.CONDITION_REQUIRED.name()));
		mockMvc.perform(json(bearer(post("/api/workspaces/%d/condition".formatted(s.workspaceId())), s.guest()),
			"{\"monthlyRentMax\":60,\"roomType\":\"TWO_ROOM\"}"));

		mockMvc.perform(bearer(get(path).param("candidateId", candidateId.toString()), s.guest()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.region").value("성수역 인근 주택가"))
			.andExpect(jsonPath("$.links[?(@.site == 'NAVER_LAND')].url").value(
				contains(allOf(startsWith("https://fin.land.naver.com/map?center=127."),
					containsString("&tradeTypes=B2&"), containsString("&rentPrice=0-600000"),
					containsString("&roomCount=RCF02")))))
			.andExpect(jsonPath("$.links[?(@.site == 'NAVER_LAND')].appliedConditions[*]").value(
				containsInAnyOrder("LOCATION", "MONTHLY_RENT", "ROOM_TYPE")))
			.andExpect(jsonPath("$.links[?(@.site == 'NAVER_LAND')].excludedConditions[*]").isEmpty())
			.andExpect(jsonPath("$.links[?(@.site == 'DABANG')].url").value(
				contains(allOf(startsWith("https://dabangapp.com/map/onetwo?"),
					containsString("priceRange=%7B%22min%22%3A0%2C%22max%22%3A60%7D"),
					containsString("roomTypeList=%5B%22TWO_ROOM%22%5D"), containsString("&m_lat=37.")))))
			.andExpect(jsonPath("$.links[?(@.site == 'DABANG')].excludedConditions[*]").isEmpty())
			.andExpect(jsonPath("$.links[?(@.site == 'DABANG')].fallback").value(contains(false)));

		mockMvc.perform(bearer(get(path).param("candidateId", "9999"), s.guest())).andExpect(status().isNotFound());
		mockMvc.perform(bearer(get(path), s.guest())).andExpect(status().isBadRequest());
		Long other = createWorkspace(s.host(), "다른방");
		mockMvc.perform(bearer(get("/api/workspaces/%d/listing-links".formatted(other)).param("candidateId", candidateId.toString()), s.host()))
			.andExpect(status().isNotFound());
	}
}
