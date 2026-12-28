package com.chaosmind.document;

import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

interface Versions extends JpaRepository<DocumentVersion, UUID> {

    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Document d where d.id = :id")
    Optional<Document> lockDocument(UUID id);

    @Query("select max(v.revision) from DocumentVersion v where v.document.id = :id")
    int highestRevision(UUID id);

    Optional<DocumentVersion> findByDocumentIdAndRevision(UUID id, int revision);

    List<DocumentVersion> findByDocumentIdOrderByRevisionDesc(UUID id, Pageable page);

    Optional<DocumentVersion> findFirstByDocumentIdOrderByRevisionDesc(UUID id);

    @Query("""
        select v from DocumentVersion v join fetch v.document
        where (v.document.ownerId=:actor or v.document.classification='PUBLIC')
        and (:mine=false or v.document.ownerId=:actor)
        and locate(lower(:search), lower(v.filename)) > 0
        and v.revision = (select max(r.revision) from DocumentVersion r where r.document = v.document)
        order by v.createdAt desc, v.id desc
        """)
    List<DocumentVersion> latest(String actor, String search, boolean mine, Pageable page);

    @Transactional
    @Modifying
    @Query("update Document d set d.accessCount = d.accessCount + 1 where d.id = :id")
    int countAccess(UUID id);
}
