package com.ubicompsystem.document.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Matchers.anyString;
import static org.mockito.Matchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.fileUpload;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.exception.GlobalExceptionHandler;
import com.ubicompsystem.document.model.DocumentExtractionResponse;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.model.ProviderStatus;
import com.ubicompsystem.document.service.ApiTokenService;
import com.ubicompsystem.document.service.DocumentExtractionService;
import com.ubicompsystem.document.service.ProviderRouter;
import java.util.Collections;
import org.junit.Before;
import org.junit.Test;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.method.ControllerAdviceBean;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;

public class DocumentExtractionControllerTest {

    private DocumentExtractionService extractionService;
    private ProviderRouter providerRouter;
    private ServiceConfig config;
    private MockMvc mockMvc;

    @Before
    public void setUp() {
        extractionService = mock(DocumentExtractionService.class);
        providerRouter = mock(ProviderRouter.class);
        config = new ServiceConfig();
        ReflectionTestUtils.setField(config, "apiToken", "");

        ApiTokenService tokenService = new ApiTokenService(config);
        DocumentExtractionController docController = new DocumentExtractionController(extractionService, tokenService);
        HealthController healthController = new HealthController(providerRouter);
        ProviderController providerController = new ProviderController(providerRouter);

        StaticApplicationContext appContext = new StaticApplicationContext();
        appContext.registerSingleton("globalExceptionHandler", GlobalExceptionHandler.class);
        appContext.refresh();

        ExceptionHandlerExceptionResolver exceptionResolver = new ExceptionHandlerExceptionResolver();
        exceptionResolver.setApplicationContext(appContext);
        exceptionResolver.setMessageConverters(
                Collections.<org.springframework.http.converter.HttpMessageConverter<?>>singletonList(
                        new MappingJackson2HttpMessageConverter()));
        exceptionResolver.afterPropertiesSet();

        mockMvc = MockMvcBuilders.standaloneSetup(docController, healthController, providerController)
                .setHandlerExceptionResolvers(exceptionResolver)
                .build();
    }

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    public void healthRemainsUpEvenWhenPaddleOcrIsDown() throws Exception {
        when(providerRouter.checkAllProviderHealth()).thenReturn(
                Collections.singletonMap("PADDLE_OCR", new ProviderStatus("PADDLE_OCR", true, false, "DOWN", "unavailable")));

        String body = mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = objectMapper.readTree(body);
        assertEquals("UP", root.path("status").asText());
        assertTrue(root.path("ready").asBoolean());
        assertFalse(root.path("providers").path("PADDLE_OCR").path("healthy").asBoolean());
    }

    @Test
    public void extractReturnsSuccessJson() throws Exception {
        DocumentExtractionResponse resp = new DocumentExtractionResponse();
        resp.setSuccess(true);
        resp.setRequestId("req-abc");
        resp.setProvider("PADDLE_OCR");
        resp.setRawTextBlocks(Collections.singletonList(
                new OcrTextBlock("PASSPORT", 0.99, Collections.<java.util.List<Double>>emptyList())));

        when(extractionService.extract(
                eq("req-abc"),
                org.mockito.Matchers.any(byte[].class),
                eq("doc.png"),
                eq("image/png"),
                anyString(),
                anyString(),
                anyString()))
                .thenReturn(resp);

        MockMultipartFile file = new MockMultipartFile("file", "doc.png", "image/png", new byte[]{1, 2, 3});
        String body = mockMvc.perform(fileUpload("/api/v1/documents/extract")
                .file(file)
                .param("requestId", "req-abc")
                .param("documentType", "PASSPORT")
                .param("issuingCountry", "AUT")
                .param("provider", "PADDLE_OCR"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = objectMapper.readTree(body);
        assertTrue(root.path("success").asBoolean());
        assertEquals("req-abc", root.path("requestId").asText());
        assertEquals("PASSPORT", root.path("rawTextBlocks").get(0).path("text").asText());
    }

    @Test
    public void invalidTokenReturns401() throws Exception {
        ReflectionTestUtils.setField(config, "apiToken", "expected-secret");
        MockMultipartFile file = new MockMultipartFile("file", "doc.png", "image/png", new byte[]{1, 2, 3});

        // Health stays open without token
        when(providerRouter.checkAllProviderHealth()).thenReturn(
                Collections.singletonMap("PADDLE_OCR", new ProviderStatus("PADDLE_OCR", true, true, "UP", "ok")));
        mockMvc.perform(get("/api/v1/health")).andExpect(status().isOk());

        // Missing token -> 401
        String body = mockMvc.perform(fileUpload("/api/v1/documents/extract").file(file))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = objectMapper.readTree(body);
        assertFalse(root.path("success").asBoolean());
        assertEquals("UNAUTHORIZED", root.path("error").path("code").asText());

        // Wrong token -> 401
        mockMvc.perform(fileUpload("/api/v1/documents/extract")
                .file(file)
                .header("X-API-Token", "wrong-secret"))
                .andExpect(status().isUnauthorized());

        // Correct Bearer token -> passes auth and invokes service
        DocumentExtractionResponse okResp = new DocumentExtractionResponse();
        okResp.setSuccess(true);
        okResp.setRequestId("req-bearer");
        when(extractionService.extract(
                anyString(),
                org.mockito.Matchers.any(byte[].class),
                anyString(),
                anyString(),
                org.mockito.Matchers.isNull(String.class),
                org.mockito.Matchers.isNull(String.class),
                org.mockito.Matchers.isNull(String.class)))
                .thenReturn(okResp);

        mockMvc.perform(fileUpload("/api/v1/documents/extract")
                .file(file)
                .header("Authorization", "Bearer expected-secret"))
                .andExpect(status().isOk());
    }

    @Test
    public void serviceExceptionReturnsMappedHttpStatus() throws Exception {
        when(extractionService.extract(
                anyString(),
                org.mockito.Matchers.any(byte[].class),
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                anyString()))
                .thenThrow(new DocumentServiceException(ErrorCode.PROVIDER_UNAVAILABLE, "down"));

        MockMultipartFile file = new MockMultipartFile("file", "doc.png", "image/png", new byte[]{1, 2, 3});
        String body = mockMvc.perform(fileUpload("/api/v1/documents/extract")
                .file(file)
                .param("documentType", "")
                .param("issuingCountry", "")
                .param("provider", ""))
                .andExpect(status().isServiceUnavailable())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = objectMapper.readTree(body);
        assertFalse(root.path("success").asBoolean());
        assertEquals("PROVIDER_UNAVAILABLE", root.path("error").path("code").asText());
    }

    @Test
    public void postWithNoBodyReturns415InvalidRequest() throws Exception {
        String body = mockMvc.perform(post("/api/v1/documents/extract"))
                .andExpect(status().isUnsupportedMediaType())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = objectMapper.readTree(body);
        assertFalse(root.path("success").asBoolean());
        assertEquals("INVALID_REQUEST", root.path("error").path("code").asText());
        assertTrue(root.path("error").path("message").asText().contains("multipart/form-data"));
    }

    @Test
    public void multipartWithoutFilePartReturns400InvalidRequest() throws Exception {
        String body = mockMvc.perform(fileUpload("/api/v1/documents/extract")
                .param("requestId", "req-no-file"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = objectMapper.readTree(body);
        assertFalse(root.path("success").asBoolean());
        assertEquals("INVALID_REQUEST", root.path("error").path("code").asText());
    }

    @Test
    public void wrongContentTypeJsonReturns415InvalidRequest() throws Exception {
        String body = mockMvc.perform(post("/api/v1/documents/extract")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"hello\":\"world\"}"))
                .andExpect(status().isUnsupportedMediaType())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = objectMapper.readTree(body);
        assertFalse(root.path("success").asBoolean());
        assertEquals("INVALID_REQUEST", root.path("error").path("code").asText());
    }

    @Test
    public void getOnExtractUrlReturns405InvalidRequest() throws Exception {
        String body = mockMvc.perform(get("/api/v1/documents/extract"))
                .andExpect(status().isMethodNotAllowed())
                .andReturn().getResponse().getContentAsString();
        JsonNode root = objectMapper.readTree(body);
        assertFalse(root.path("success").asBoolean());
        assertEquals("INVALID_REQUEST", root.path("error").path("code").asText());
    }
}
