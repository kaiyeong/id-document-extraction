package com.ubicompsystem.document.parser;

import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.parser.profile.DocumentProfile;
import com.ubicompsystem.document.parser.profile.NationalIdProfile;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class NationalIdParser {

    public ParsedDocumentData parse(DocumentProfile profile, List<OcrTextBlock> blocks) {
        if (!(profile instanceof NationalIdProfile)) {
            throw new DocumentServiceException(
                    ErrorCode.UNSUPPORTED_DOCUMENT,
                    "Profile '" + (profile != null ? profile.getProfileId() : "null") + "' does not support national ID parsing."
            );
        }
        return ((NationalIdProfile) profile).parse(blocks);
    }
}
