#include "fit.hpp"
using namespace fit;
int main(int ac,char**av){ std::string kind=av[1],file=av[2]; int a=atoi(av[3]),d=atoi(av[4]),e=atoi(av[5]),div=atoi(av[6]); bool mir=atoi(av[7]);
 Tree tgt(read(file)); double b[6]={1e9,1e9,1e9,-1e9,-1e9,-1e9}; for(auto&t:tgt.t)for(auto&p:t)for(int k=0;k<3;++k){b[k]=std::min(b[k],p[k]);b[3+k]=std::max(b[3+k],p[k]);}
 if(mir){b[4]=std::max(b[4],-b[1]);b[1]=-b[4];}
 Cage c=kind=="box"?box(b,a,d,e):ball(b,a); Plan p; p.mirror=mir; onto(c,tgt,p); printf("%s %s: %s\n",kind.c_str(),file.c_str(),say(c,tgt).c_str());
 for(int i=0;i<div;++i){ c=divide_smooth(c); p.rounds=12;p.even0=1;p.even=0.005; p.level=1; p.gap=3; onto(c,tgt,p); printf("  divided: %s\n",say(c,tgt,2).c_str()); }
 std::ofstream o(file+"."+kind+".cage"); o.precision(10); for(double v:pack(c))o<<v<<" ";
}
