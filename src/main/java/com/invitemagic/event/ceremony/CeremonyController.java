package com.invitemagic.event.ceremony;

import com.invitemagic.auth.CustomerMessages;
import jakarta.validation.Valid;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import static com.invitemagic.event.ceremony.CeremonyDtos.*;

@RestController
@RequestMapping("/api/v1/invitations/{id}/ceremonies")
class CeremonyController {
    private final CeremonyService schedules;

    CeremonyController(CeremonyService schedules) {
        this.schedules = schedules;
    }

    @GetMapping
    Schedule get(@PathVariable long id) {
        return schedules.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Schedule add(@PathVariable long id, @Valid @RequestBody Write request) {
        return schedules.add(id, request);
    }

    @PutMapping("/{ceremonyId}")
    Schedule edit(@PathVariable long id, @PathVariable long ceremonyId, @Valid @RequestBody Write request) {
        return schedules.edit(id, ceremonyId, request);
    }

    @DeleteMapping("/{ceremonyId}")
    Schedule delete(@PathVariable long id, @PathVariable long ceremonyId,
            @RequestParam long scheduleVersion, @RequestParam long version) {
        return schedules.delete(id, ceremonyId, scheduleVersion, version);
    }

    @PutMapping("/order")
    Schedule reorder(@PathVariable long id, @Valid @RequestBody Reorder request) {
        return schedules.reorder(id, request);
    }

    @ExceptionHandler({PessimisticLockingFailureException.class, OptimisticLockingFailureException.class})
    ResponseEntity<ProblemDetail> concurrentUpdate() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, CustomerMessages.detail(CeremonyService.CONFLICT)));
    }
}
