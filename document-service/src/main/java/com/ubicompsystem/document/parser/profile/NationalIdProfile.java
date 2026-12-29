package com.ubicompsystem.document.parser.profile;

import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.parser.ParsedDocumentData;
import java.util.List;

/**
 * Profile extension for national ID cards that implement field extraction and validation.
 */
public interface NationalIdProfile extends DocumentProfile {

    ParsedDocumentData parse(List<OcrTextBlock> textBlocks);
}
