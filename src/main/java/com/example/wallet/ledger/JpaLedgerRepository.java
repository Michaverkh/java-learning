package com.example.wallet.ledger;

import com.example.wallet.ledger.entity.LedgerEntryEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface JpaLedgerRepository extends JpaRepository<LedgerEntryEntity, UUID> {
    @Query(value = """
                        select new com.example.wallet.ledger.OperationItem(
                            e.id, e.operationId, e.operationType, e.amount, e.balanceAfter, e.createdAt
                        )
                        from LedgerEntryEntity e
                        where e.accountId = :accountId
                          and (:operationType is null or e.operationType = :operationType)
            and (cast(:dateFrom as Instant) is null or e.createdAt >= :dateFrom)
            and (cast(:dateTo as Instant) is null or e.createdAt < :dateTo)
                        order by e.createdAt desc, e.id desc
            """,
            countQuery = """
                                        select count(e)
                                        from LedgerEntryEntity e
                                        where e.accountId = :accountId
                                          and (:operationType is null or e.operationType = :operationType)
                    and (cast(:dateFrom as Instant) is null or e.createdAt >= :dateFrom)
                    and (cast(:dateTo as Instant) is null or e.createdAt < :dateTo)
                    """)
    Page<OperationItem> findAllWithFilters(
            @Param("accountId") UUID accountId,
            @Param("dateFrom") Instant dateFrom,
            @Param("dateTo") Instant dateTo,
            @Param("operationType") OperationType operationType,
            Pageable pageable
    );

    // TODO: тестовый метод для тестирования N + 1
    @Query(value = """
            select e
            from LedgerEntryEntity e
            order by e.createdAt desc, e.id desc
            """,
            countQuery = """
                    select count(e)
                    from LedgerEntryEntity e
                    """
    )
    Page<LedgerEntryEntity> findAllForNPlusOneTesting(Pageable pageable);
}
