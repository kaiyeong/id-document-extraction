package com.ubicompsystem.document.controller;

import com.ubicompsystem.document.model.HealthResponse;
import com.ubicompsystem.document.service.ProviderRouter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
@RequestMapping("/api/v1")
public class HealthController {

    private final ProviderRouter providerRouter;

    @Autowired
    public HealthController(ProviderRouter providerRouter) {
        this.providerRouter = providerRouter;
    }

    @RequestMapping(value = "/health", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<HealthResponse> health() {
        HealthResponse response = new HealthResponse();
        response.setStatus("UP");
        response.setReady(true);
        response.setService("document-service");
        response.setVersion("1.0.0-SNAPSHOT");
        response.setProviders(providerRouter.checkAllProviderHealth());
        return new ResponseEntity<HealthResponse>(response, HttpStatus.OK);
    }
}
