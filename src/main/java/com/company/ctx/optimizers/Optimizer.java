package com.company.ctx.optimizers;

import com.company.ctx.core.OptimizationInput;
import com.company.ctx.core.OptimizationResult;

public interface Optimizer {
    boolean supports(OptimizationInput input);

    OptimizationResult optimize(OptimizationInput input);

    String name();
}
