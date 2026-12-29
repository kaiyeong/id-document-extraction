package com.ubicompsystem.document.service;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.parser.ParsedDocumentData;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ConfidenceEvaluationService {

    private static final Set<String> NON_CRITICAL_FIELDS = new HashSet<String>(
            Arrays.asList("address", "middleName", "issueDate")
    );

    private final ServiceConfig config;

    @Autowired
    public ConfidenceEvaluationService(ServiceConfig config) {
        this.config = config;
    }

    public Map<String, Object> evaluate(ParsedDocumentData data) {
        Map<String, Object> fieldDetails = new LinkedHashMap<String, Object>();
        double criticalMin = config.getCriticalConfidenceMinimum();
        double nonCriticalMin = config.getNonCriticalConfidenceMinimum();

        double sum = 0.0;
        int count = 0;

        Double firstConf = data.getFieldConfidences().get("firstName");
        Double lastConf = data.getFieldConfidences().get("lastName");
        boolean componentNameBelowThreshold =
                (firstConf != null && firstConf < criticalMin)
                || (lastConf != null && lastConf < criticalMin);

        for (Map.Entry<String, Double> entry : data.getFieldConfidences().entrySet()) {
            String field = entry.getKey();
            double score = entry.getValue() != null ? entry.getValue() : 0.0;
            String source = data.getFieldSources().get(field);
            boolean nonCritical = NON_CRITICAL_FIELDS.contains(field);
            double threshold = nonCritical ? nonCriticalMin : criticalMin;
            boolean meets = score >= threshold;

            if (!meets) {
                if (nonCritical) {
                    data.getWarnings().add(
                            "Low confidence on non-critical field '" + field + "' (" + round4(score) + " < " + threshold + ")."
                    );
                } else {
                    if (!("fullName".equals(field) && componentNameBelowThreshold)) {
                        data.getWarnings().add(
                                "Low confidence on critical field '" + field + "' (" + round4(score) + " < " + threshold + ")."
                        );
                    }
                    data.getReasons().add("LOW_CONFIDENCE_CRITICAL_FIELD");
                    data.setManualVerificationRequired(true);
                }
            }

            Map<String, Object> fMeta = new LinkedHashMap<String, Object>();
            fMeta.put("score", round4(score));
            fMeta.put("source", source != null ? source : "OCR_LINE_CONFIDENCE");
            fMeta.put("critical", !nonCritical);
            fMeta.put("threshold", threshold);
            fMeta.put("meetsThreshold", meets);
            fieldDetails.put(field, fMeta);

            sum += score;
            count++;
        }

        double overall = count > 0 ? round4(sum / count) : 0.0;

        Map<String, Object> summary = new LinkedHashMap<String, Object>();
        summary.put("overall", overall);
        summary.put("minimumThreshold", config.getConfidenceMinimum());
        summary.put("methodology", "JAVA_OCR_LINE_AND_MRZ_CHECKSUM_DERIVED");
        summary.put("fields", fieldDetails);
        return summary;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
