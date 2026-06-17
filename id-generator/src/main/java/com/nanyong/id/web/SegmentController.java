package com.nanyong.id.web;

import com.nanyong.common.api.Result;
import com.nanyong.id.segment.SegmentIdService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/id")
public class SegmentController {

    private final SegmentIdService segmentIdService;

    public SegmentController(SegmentIdService segmentIdService) {
        this.segmentIdService = segmentIdService;
    }

    @GetMapping("/segment")
    public Result<Long> segment(@RequestParam String bizTag) {
        return Result.ok(segmentIdService.nextId(bizTag));
    }
}
