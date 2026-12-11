package com.galactique.gestionecole.tuition.application;

import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.galactique.gestionecole.employees.application.EmployeeActor;
import com.galactique.gestionecole.establishments.domain.EstablishmentRepository;
import com.galactique.gestionecole.tuition.domain.*;

@Service
public class PaymentOrderConfigurationService {
    private final PaymentOrderRepository repository;
    private final PaymentScheduleApplicationService access;
    private final EstablishmentRepository establishments;
    public PaymentOrderConfigurationService(PaymentOrderRepository repository,PaymentScheduleApplicationService access,EstablishmentRepository establishments) {
        this.repository=repository;this.access=access;this.establishments=establishments;
    }
    @Transactional(readOnly=true) public PaymentOrder.Configuration get(UUID school,EmployeeActor actor) {
        access.requireSchool(school,actor); return repository.configuration(school);
    }
    public record Entry(UUID feeTypeId,boolean blocking) { }
    @Transactional public PaymentOrder.Configuration save(UUID school,boolean enabled,PaymentOrder.Mode mode,long version,List<Entry> entries,EmployeeActor actor) {
        access.requireSchool(school,actor);
        establishments.findByIdForUpdate(school).orElseThrow(TuitionNotFoundException::new);
        var current=repository.configuration(school);
        if(current.version()!=version) { throw new TuitionConflictException(); }
        Set<UUID> ids=new HashSet<>();
        if(mode==null || entries==null || entries.size()!=current.feeTypes().size()
            || entries.stream().anyMatch(e->e==null || !ids.add(e.feeTypeId()))
            || !ids.equals(new HashSet<>(current.feeTypes().stream().map(PaymentOrder.Type::feeTypeId).toList()))) {
            throw new TuitionValidationException("Provide every active fee type of this establishment exactly once");
        }
        Map<UUID,String> names=new HashMap<>();current.feeTypes().forEach(t->names.put(t.feeTypeId(),t.name()));
        List<PaymentOrder.Type> types=new ArrayList<>();
        for(int i=0;i<entries.size();i++) { var e=entries.get(i);types.add(new PaymentOrder.Type(e.feeTypeId(),names.get(e.feeTypeId()),i+1,e.blocking())); }
        repository.save(school,new PaymentOrder.Configuration(enabled,mode,version,List.copyOf(types)),actor.username());
        return repository.configuration(school);
    }
}
