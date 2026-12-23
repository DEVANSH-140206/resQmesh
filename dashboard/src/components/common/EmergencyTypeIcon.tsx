import React from 'react';
import { EmergencyType } from '../../types/incident';
import {
  Flame,
  Waves,
  HeartPulse,
  UserX,
  AlertOctagon,
  ShieldAlert,
  Zap,
  Radio,
  Car,
} from 'lucide-react';

interface EmergencyTypeIconProps {
  type: EmergencyType;
  className?: string;
}

export const EmergencyTypeIcon: React.FC<EmergencyTypeIconProps> = ({ type, className = 'w-4 h-4' }) => {
  switch (type) {
    case 'FIRE':
      return <Flame className={`${className} text-orange-400`} />;
    case 'FLOOD':
      return <Waves className={`${className} text-blue-400`} />;
    case 'MEDICAL':
      return <HeartPulse className={`${className} text-rose-400`} />;
    case 'TRAPPED_PERSON':
      return <UserX className={`${className} text-red-400`} />;
    case 'ACCIDENT':
      return <Car className={`${className} text-amber-400`} />;
    case 'VIOLENCE_SECURITY':
      return <ShieldAlert className={`${className} text-purple-400`} />;
    case 'NATURAL_DISASTER':
      return <Zap className={`${className} text-yellow-400`} />;
    case 'SOS':
      return <AlertOctagon className={`${className} text-red-500`} />;
    case 'OTHER':
    default:
      return <Radio className={`${className} text-slate-400`} />;
  }
};
