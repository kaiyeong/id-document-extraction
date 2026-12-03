package com.ubicompsystem.document.controller;

import com.ubicompsystem.document.model.ProviderStatus;
import com.ubicompsystem.document.service.ProviderRouter;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
@RequestMapping("/api/v1/providers")
public class ProviderController {

    private final ProviderRouter providerRouter;

    @Autowired
    public ProviderController(ProviderRouter providerRouter) {
        this.providerRouter = providerRouter;
    }

    @RequestMapping(method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<Map<String, ProviderStatus>> listProviders() {
        return new ResponseEntity<Map<String, ProviderStatus>>(providerRouter.checkAllProviderHealth(), HttpStatus.OK);
    }

    @RequestMapping(value = "/{providerName}/health", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public ResponseEntity<ProviderStatus> providerHealth(@PathVariable("providerName") String providerName) {
        return new ResponseEntity<ProviderStatus>(providerRouter.checkProviderHealth(providerName), HttpStatus.OK);
    }
}
