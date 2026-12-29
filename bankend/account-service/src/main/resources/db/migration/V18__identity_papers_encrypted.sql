-- The papers are now saved encrypted (PaperBox), and an encrypted address is longer than the address.
ALTER TABLE account_verification MODIFY residential_address TEXT NULL;

-- The papers are only for the decision. Those of old decisions are deleted now; new ones are deleted with the decision.
UPDATE account_verification SET identity_document_image = NULL, identity_face_video = NULL WHERE identity_status <> 'PENDING_REVIEW';
UPDATE account_verification SET upgrade_document_image = NULL, upgrade_face_video = NULL, residential_address = NULL
 WHERE upgrade_status <> 'PENDING_REVIEW';
