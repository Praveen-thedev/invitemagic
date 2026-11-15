package com.invitemagic.guest;

import com.invitemagic.auth.CurrentCustomer;
import com.invitemagic.invitation.*;
import com.invitemagic.rsvp.*;
import com.invitemagic.sharing.InvitationShareService;
import jakarta.validation.Validator;
import org.apache.commons.csv.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

@Service
public class GuestService {
    private final InvitationGuestRepository guests;
    private final InvitationRepository invitations;
    private final InvitationRsvpRepository rsvps;
    private final CurrentCustomer current;
    private final InvitationShareService shares;
    private final Validator validator;
    public GuestService(InvitationGuestRepository guests,InvitationRepository invitations,InvitationRsvpRepository rsvps,
                        CurrentCustomer current,InvitationShareService shares,Validator validator) {
        this.guests=guests; this.invitations=invitations; this.rsvps=rsvps; this.current=current; this.shares=shares; this.validator=validator;
    }
    private Invitation owned(Long id,boolean write) {
        return (write?invitations.findOwnedForUpdate(id,current.customerId()):invitations.findByIdAndEventCustomerId(id,current.customerId()))
                .orElseThrow(()->current.notFound(id));
    }
    private InvitationGuest guest(Long id,Long guestId) {
        return guests.findByIdAndInvitationIdAndDeletedFalse(guestId,id).orElseThrow(()->error(HttpStatus.NOT_FOUND,"Guest not found"));
    }
    private GuestDtos.View view(InvitationGuest g,RsvpResponse response,int count) {
        return new GuestDtos.View(g.getId(),g.getGuestName(),g.getEmail(),g.getPhoneNumber(),g.getHouseholdName(),g.getInvitedSeats(),
                response==null?"PENDING":response.name(),count,g.getCreatedAt(),g.getUpdatedAt(),g.getVersion());
    }
    private GuestDtos.View view(InvitationGuest g) {
        var row=rsvps.findByGuestId(g.getId());
        return view(g,row.map(InvitationRsvp::getResponse).orElse(null),row.map(InvitationRsvp::getAttendeeCount).orElse(0));
    }
    @Transactional
    public GuestDtos.View create(Long id,GuestDtos.Create request) {
        var invitation=owned(id,true);
        if(guests.countByInvitationIdAndDeletedFalse(id)>=10000) throw error(HttpStatus.CONFLICT,"Guest limit reached");
        return view(guests.saveAndFlush(new InvitationGuest(invitation,request)),null,0);
    }
    @Transactional(readOnly=true)
    public GuestDtos.View detail(Long id,Long guestId) { owned(id,false); return view(guest(id,guestId)); }
    @Transactional(readOnly=true)
    public Page<GuestDtos.View> list(Long id,String search,String status,Pageable page) {
        owned(id,false);
        if(search.length()>190) throw error(HttpStatus.BAD_REQUEST,"Search is too long");
        String filter=status.toUpperCase(Locale.ROOT); if(filter.equals("ACCEPTED"))filter="ATTENDING";
        if(!Set.of("ALL","PENDING","ATTENDING","DECLINED","MAYBE").contains(filter)) throw error(HttpStatus.BAD_REQUEST,"Invalid guest status");
        return guests.search(id,search.trim(),filter,page).map(row->view(row.getGuest(),row.getResponse(),row.getAttendingCount()==null?0:row.getAttendingCount()));
    }
    @Transactional
    public GuestDtos.View patch(Long id,Long guestId,GuestDtos.Patch request) {
        owned(id,true); var g=guest(id,guestId);
        if(g.getVersion()!=request.version()) throw error(HttpStatus.CONFLICT,"Guest changed; reload and retry");
        var response=rsvps.findByGuestId(guestId);
        if(request.invitedSeats()!=null && response.isPresent() && response.get().getAttendeeCount()>request.invitedSeats())
            throw error(HttpStatus.CONFLICT,"Invited seats cannot be below confirmed attendance");
        g.patch(request); guests.flush(); return view(g);
    }
    @Transactional
    public void delete(Long id,Long guestId) { owned(id,true); guest(id,guestId).delete(); }
    @Transactional(readOnly=true)
    public GuestDtos.Summary summary(Long id) {
        owned(id,false); var t=guests.totals(id);
        return new GuestDtos.Summary(t.getTotal(),t.getPending(),t.getAccepted(),t.getDeclined(),t.getMaybe(),t.getSeats(),t.getAttendees());
    }
    @Transactional(readOnly=true)
    public GuestDtos.PublicView publicView(String token) {
        var share=shares.guestAccess(token);
        var g=guest(share.getInvitation().getId(),share.getGuestId());
        return new GuestDtos.PublicView(g.getGuestName(),g.getInvitedSeats(),shares.personalizedInvitation(token));
    }
    private static final List<String> HEADER=List.of("guestName","email","phoneNumber","householdName","invitedSeats");
    private List<String> fingerprint(InvitationGuest g) {
        return Arrays.asList(g.getGuestName().toLowerCase(Locale.ROOT),g.getEmail(),g.getPhoneNumber(),g.getHouseholdName(),Integer.toString(g.getInvitedSeats()));
    }
    @Transactional
    public GuestDtos.ImportResult importCsv(Long id,MultipartFile file) {
        var invitation=owned(id,true);
        if(file.getSize()>2*1024*1024) throw error(HttpStatus.PAYLOAD_TOO_LARGE,"CSV exceeds 2 MiB");
        long line=1;
        try(var input=file.getInputStream()) {
            byte[] bytes=input.readNBytes(2*1024*1024+1);
            if(bytes.length>2*1024*1024) throw error(HttpStatus.PAYLOAD_TOO_LARGE,"CSV exceeds 2 MiB");
            String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            if(text.startsWith("\uFEFF")) text=text.substring(1);
            try(var parser=CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true)
                    .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW).get().parse(new StringReader(text))) {
                if(!parser.getHeaderNames().equals(HEADER)) throw error(HttpStatus.BAD_REQUEST,"CSV header must be guestName,email,phoneNumber,householdName,invitedSeats");
                Set<List<String>> existing=new HashSet<>();
                var currentGuests=guests.findByInvitationIdAndDeletedFalseOrderByIdAsc(id);
                currentGuests.forEach(g->existing.add(fingerprint(g)));
                List<InvitationGuest> added=new ArrayList<>();
                for(var record:parser) {
                    line=parser.getCurrentLineNumber();
                    if(added.size()>=1000) throw error(HttpStatus.BAD_REQUEST,"CSV exceeds 1000 rows");
                    if(record.size()!=5) throw error(HttpStatus.BAD_REQUEST,"Invalid CSV column count at line "+line);
                    Integer seats=record.get(4).isBlank()?1:Integer.valueOf(record.get(4).trim());
                    var request=new GuestDtos.Create(record.get(0),record.get(1).trim(),record.get(2).trim(),record.get(3),seats);
                    if(!validator.validate(request).isEmpty()) throw error(HttpStatus.BAD_REQUEST,"Invalid guest fields at line "+line);
                    var g=new InvitationGuest(invitation,request);
                    if(!existing.add(fingerprint(g))) throw error(HttpStatus.CONFLICT,"Duplicate guest at CSV line "+line+"; review before importing");
                    added.add(g);
                }
                if(added.isEmpty()) throw error(HttpStatus.BAD_REQUEST,"CSV contains no guests");
                if(currentGuests.size()+added.size()>10000) throw error(HttpStatus.CONFLICT,"Guest limit reached");
                guests.saveAll(added); guests.flush(); return new GuestDtos.ImportResult(added.size());
            }
        } catch(IOException|IllegalArgumentException|UncheckedIOException e) {
            throw error(HttpStatus.BAD_REQUEST,"Malformed CSV near line "+line);
        }
    }
    @Transactional(readOnly=true)
    public byte[] exportCsv(Long id) {
        owned(id,false);
        try(var text=new StringWriter();var printer=new CSVPrinter(text,CSVFormat.RFC4180)) {
            printer.printRecord("guestName","email","phoneNumber","householdName","invitedSeats","status","attendingCount");
            // Fetch pages with the current response in one query per page, avoiding N+1 loads.
            int page=0; Page<InvitationGuestRepository.Row> rows;
            do {
                rows=guests.search(id,"","ALL",PageRequest.of(page++,100,Sort.by("id")));
                for(var r:rows) {
                    var g=r.getGuest();
                    printer.printRecord(csvSafe(g.getGuestName()),csvSafe(g.getEmail()),csvSafe(g.getPhoneNumber()),csvSafe(g.getHouseholdName()),
                            g.getInvitedSeats(),r.getResponse()==null?"PENDING":r.getResponse().name(),r.getAttendingCount()==null?0:r.getAttendingCount());
                }
            } while(rows.hasNext());
            printer.flush(); return text.toString().getBytes(StandardCharsets.UTF_8);
        } catch(IOException e) { throw error(HttpStatus.INTERNAL_SERVER_ERROR,"Export failed"); }
    }
    static String csvSafe(String value) {
        if(value==null||value.isEmpty()) return "";
        if(Character.isWhitespace(value.charAt(0))||Character.isISOControl(value.charAt(0))||"=+-@".indexOf(value.charAt(0))>=0) return "'"+value;
        return value;
    }
    private static ResponseStatusException error(HttpStatus code,String message){return new ResponseStatusException(code,message);}
}
